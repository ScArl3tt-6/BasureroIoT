/*
  Basurero Inteligente IoT - Evaluacion 3 (version con comunicacion segura)
  Asignatura: Aplicaciones Moviles para IoT (TI3042)

  Que hace:
  - Detecta presencia con un sensor ultrasonico y abre la tapa con un servo.
  - Cuenta cuantas veces se uso el basurero (tambien cuenta la apertura desde la app).
  - Mide el nivel de llenado con un segundo sensor ultrasonico.
  - Envia el estado por Bluetooth (HC-05) y recibe ordenes del celular.

  Comunicacion segura (novedad de la Evaluacion 3):
  - Cada linea que sale del Arduino lleva una firma:   TEXTO*firma   (HMAC-SHA256, 8 caracteres)
    La app comprueba la firma: si el mensaje cambio en el camino, lo descarta (integridad).
  - Las ordenes de la app NO se aceptan sueltas. Primero la app dice HOLA, el Arduino responde con un
    numero al azar (RETO) y la app envia la orden firmada con ese numero:   A:numero*firma
    El numero sirve una sola vez y vence a los 10 s: una orden copiada no se puede repetir.
  - La clave secreta (CLAVE) debe ser IGUAL en el Arduino y en la app (archivo Seguridad.kt).
*/

#include <Servo.h>
#include <SoftwareSerial.h>

// ---------- Pines ----------
const int TRIG_TAPA  = 7;   // Sensor de la tapa (presencia)
const int ECHO_TAPA  = 6;
const int TRIG_NIVEL = 10;  // Sensor de nivel (dentro del tacho)
const int ECHO_NIVEL = 11;
const int SERVO_PIN  = 5;

SoftwareSerial BT(2, 3);    // RX = pin 2 (TXD del HC-05), TX = pin 3 (RXD del HC-05 con el divisor)
Servo miServo;

// ---------- Configuracion ----------
const bool USAR_SENSOR_NIVEL = true;   // false si no hay segundo sensor
const int  UMBRAL_DISTANCIA  = 15;     // cm para abrir la tapa
const int  ANGULO_CERRADO    = 0;      // angulo del servo con la tapa cerrada
const int  ANGULO_ABIERTO    = 90;     // angulo del servo con la tapa abierta (si gira al reves: cerrado=90, abierto=0)
const int  DIST_VACIO_CM     = 16;     // distancia del sensor de nivel al fondo con el tacho VACIO (medir y ajustar)
const int  DIST_LLENO_CM     = 3;      // distancia con el tacho LLENO (no usar menos de 3 cm)
const int  NIVEL_ALERTA      = 80;     // % desde el cual se avisa "lleno"
const unsigned long TIEMPO_ABIERTA = 3000;   // ms que queda abierta
const unsigned long TIEMPO_MAXIMO  = 15000;  // ms maximos abierta (evita que un obstaculo la deje abierta)
const unsigned long TIEMPO_BLOQUEO = 1000;   // ms de espera despues de cerrar
const unsigned long VIDA_RETO      = 10000;  // ms que dura un RETO
const char CLAVE[] = "Ctk!Basu-17Dic26-Pw9x";  // clave secreta compartida con la app (Seguridad.kt)

// ---------- Variables de estado ----------
bool tapaAbierta = false;
int usos = 0;
unsigned long instanteApertura = 0;
unsigned long inicioApertura = 0;
unsigned long ultimaLectura = 0;
unsigned long bloqueoHasta = 0;
unsigned long ultimoCaracter = 0;
char linea[40];
uint8_t largoLinea = 0;
char retoActual[9];
bool retoVigente = false;
unsigned long retoHasta = 0;
unsigned long contadorReto = 0;

// =====================================================================
//  SHA-256 y HMAC (sin librerias externas)
// =====================================================================
const uint32_t K256[64] PROGMEM = {
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
};

struct Sha {
  uint32_t h[8];
  uint8_t buf[64];
  uint8_t n;
  uint32_t total;
};

uint32_t giro(uint32_t x, uint8_t n) { return (x >> n) | (x << (32 - n)); }

void shaBloque(Sha &s) {
  uint32_t w[64];
  for (uint8_t i = 0; i < 16; i++) {
    w[i] = ((uint32_t)s.buf[i * 4] << 24) | ((uint32_t)s.buf[i * 4 + 1] << 16) |
           ((uint32_t)s.buf[i * 4 + 2] << 8) | (uint32_t)s.buf[i * 4 + 3];
  }
  for (uint8_t i = 16; i < 64; i++) {
    uint32_t s0 = giro(w[i - 15], 7) ^ giro(w[i - 15], 18) ^ (w[i - 15] >> 3);
    uint32_t s1 = giro(w[i - 2], 17) ^ giro(w[i - 2], 19) ^ (w[i - 2] >> 10);
    w[i] = w[i - 16] + s0 + w[i - 7] + s1;
  }
  uint32_t a = s.h[0], b = s.h[1], c = s.h[2], d = s.h[3], e = s.h[4], f = s.h[5], g = s.h[6], h = s.h[7];
  for (uint8_t i = 0; i < 64; i++) {
    uint32_t S1 = giro(e, 6) ^ giro(e, 11) ^ giro(e, 25);
    uint32_t ch = (e & f) ^ ((~e) & g);
    uint32_t t1 = h + S1 + ch + pgm_read_dword(&K256[i]) + w[i];
    uint32_t S0 = giro(a, 2) ^ giro(a, 13) ^ giro(a, 22);
    uint32_t maj = (a & b) ^ (a & c) ^ (b & c);
    uint32_t t2 = S0 + maj;
    h = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + t2;
  }
  s.h[0] += a; s.h[1] += b; s.h[2] += c; s.h[3] += d; s.h[4] += e; s.h[5] += f; s.h[6] += g; s.h[7] += h;
}

void shaInicio(Sha &s) {
  const uint32_t ini[8] = {0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19};
  for (uint8_t i = 0; i < 8; i++) s.h[i] = ini[i];
  s.n = 0;
  s.total = 0;
}

void shaAgregar(Sha &s, const uint8_t *d, uint16_t largo) {
  for (uint16_t i = 0; i < largo; i++) {
    s.buf[s.n++] = d[i];
    s.total++;
    if (s.n == 64) { shaBloque(s); s.n = 0; }
  }
}

void shaFin(Sha &s, uint8_t salida[32]) {
  uint32_t bits = s.total * 8;
  uint8_t uno = 0x80, cero = 0;
  shaAgregar(s, &uno, 1);
  while (s.n != 56) shaAgregar(s, &cero, 1);
  for (uint8_t i = 0; i < 4; i++) shaAgregar(s, &cero, 1);          // la mitad alta del largo es 0
  for (int8_t i = 3; i >= 0; i--) { uint8_t b = (bits >> (i * 8)) & 0xFF; shaAgregar(s, &b, 1); }
  for (uint8_t i = 0; i < 8; i++) {
    salida[i * 4] = s.h[i] >> 24; salida[i * 4 + 1] = s.h[i] >> 16;
    salida[i * 4 + 2] = s.h[i] >> 8; salida[i * 4 + 3] = s.h[i];
  }
}

// HMAC-SHA256 del texto con la CLAVE. Entrega los 32 bytes.
void hmacSha256(const char *texto, uint8_t salida[32]) {
  uint8_t k[64];
  uint8_t interno[32];
  uint8_t lc = strlen(CLAVE);
  for (uint8_t i = 0; i < 64; i++) k[i] = (i < lc) ? CLAVE[i] : 0;
  Sha s;
  uint8_t pad[64];
  for (uint8_t i = 0; i < 64; i++) pad[i] = k[i] ^ 0x36;
  shaInicio(s); shaAgregar(s, pad, 64); shaAgregar(s, (const uint8_t *)texto, strlen(texto)); shaFin(s, interno);
  for (uint8_t i = 0; i < 64; i++) pad[i] = k[i] ^ 0x5c;
  shaInicio(s); shaAgregar(s, pad, 64); shaAgregar(s, interno, 32); shaFin(s, salida);
}

// Firma corta: los primeros 4 bytes del HMAC escritos como 8 caracteres hexadecimales.
void firma(const char *texto, char salida[9]) {
  uint8_t h[32];
  hmacSha256(texto, h);
  const char *hex = "0123456789abcdef";
  for (uint8_t i = 0; i < 4; i++) { salida[i * 2] = hex[h[i] >> 4]; salida[i * 2 + 1] = hex[h[i] & 15]; }
  salida[8] = 0;
}

// =====================================================================
//  Programa del basurero
// =====================================================================
void setup() {
  pinMode(TRIG_TAPA, OUTPUT);
  pinMode(ECHO_TAPA, INPUT);
  pinMode(TRIG_NIVEL, OUTPUT);
  pinMode(ECHO_NIVEL, INPUT);

  // Estado inicial: tapa cerrada
  miServo.attach(SERVO_PIN);
  miServo.write(ANGULO_CERRADO);
  delay(500);
  miServo.detach();

  Serial.begin(9600);
  BT.begin(9600);
  enviar("ESTADO:LISTO");
}

void loop() {
  leerBluetooth();

  // Leer el sensor de la tapa cada 100 ms (sin usar delay)
  if (millis() - ultimaLectura >= 100) {
    ultimaLectura = millis();
    int d = obtenerDistancia(TRIG_TAPA, ECHO_TAPA);
    bool hayObjeto = (d > 0 && d <= UMBRAL_DISTANCIA);

    if (!tapaAbierta && hayObjeto && millis() > bloqueoHasta) {
      usos++;
      abrirContenedor();
      enviarNumero("USOS:", usos);
    }
    // Si todavia hay algo frente al sensor, no cerrar (hasta un maximo de 15 s)
    if (tapaAbierta && hayObjeto && millis() - inicioApertura < TIEMPO_MAXIMO) {
      instanteApertura = millis();
    }
  }

  // Cerrar cuando pasan 3 segundos sin objeto
  if (tapaAbierta && millis() - instanteApertura >= TIEMPO_ABIERTA) {
    cerrarContenedor();
    enviarNivel();
  }
}

// ---------- Enviar al celular (siempre con firma) ----------
void enviar(const char *texto) {
  char f[9];
  firma(texto, f);
  BT.print(texto);
  BT.print('*');
  BT.println(f);
  Serial.print("TX: ");           // copia por USB para verla en el Monitor Serie
  Serial.println(texto);
}

void enviarNumero(const char *prefijo, int valor) {
  char b[24];
  snprintf(b, sizeof b, "%s%d", prefijo, valor);
  enviar(b);
}

// ---------- Tapa ----------
void abrirContenedor() {
  tapaAbierta = true;
  instanteApertura = millis();
  inicioApertura = millis();
  enviar("ESTADO:ABIERTO");
  miServo.attach(SERVO_PIN);
  moverTapa(ANGULO_CERRADO, ANGULO_ABIERTO, 15);
}

void cerrarContenedor() {
  moverTapa(ANGULO_ABIERTO, ANGULO_CERRADO, 20);
  miServo.detach();                      // el servo se suelta en reposo: ahorra energia
  tapaAbierta = false;
  bloqueoHasta = millis() + TIEMPO_BLOQUEO;
  enviar("ESTADO:CERRADO");
}

// Mueve el servo de a poco (2 grados cada vez) para que la tapa se abra y cierre suave
void moverTapa(int desde, int hasta, int espera) {
  int paso = (hasta >= desde) ? 2 : -2;
  for (int a = desde; (paso > 0) ? (a <= hasta) : (a >= hasta); a += paso) {
    miServo.write(a);
    delay(espera);
  }
  miServo.write(hasta);
}

// ---------- Sensores ----------
int obtenerDistancia(int trig, int echo) {
  digitalWrite(trig, LOW);
  delayMicroseconds(2);
  digitalWrite(trig, HIGH);
  delayMicroseconds(10);
  digitalWrite(trig, LOW);
  long duracion = pulseIn(echo, HIGH, 25000);
  if (duracion == 0) {
    return 999;   // sin eco: no hay objeto en rango
  }
  return (duracion * 0.0343) / 2;
}

// Promedio de 3 lecturas del sensor de nivel (devuelve -1 si ninguna es valida)
int medirNivelCm() {
  long suma = 0;
  int validas = 0;
  for (int i = 0; i < 3; i++) {
    int d = obtenerDistancia(TRIG_NIVEL, ECHO_NIVEL);
    if (d != 999) {
      suma += d;
      validas++;
    }
    delay(30);
  }
  if (validas == 0) return -1;
  return suma / validas;
}

void enviarNivel() {
  if (!USAR_SENSOR_NIVEL) return;
  int d = medirNivelCm();
  if (d < 0) return;   // lectura invalida
  // d = DIST_VACIO_CM -> 0 %   |   d = DIST_LLENO_CM -> 100 %
  int nivel = map(d, DIST_VACIO_CM, DIST_LLENO_CM, 0, 100);
  nivel = constrain(nivel, 0, 100);
  enviarNumero("NIVEL:", nivel);
  if (nivel >= NIVEL_ALERTA) {
    enviar("ALERTA:LLENO");
  }
}

// ---------- Bluetooth: recibir ----------
// Las lineas terminan en salto de linea. Si el celular no lo manda, se procesa tras 200 ms sin recibir nada.
void leerBluetooth() {
  while (BT.available()) {
    char c = BT.read();
    ultimoCaracter = millis();
    if (c == '\n') {
      linea[largoLinea] = 0;
      if (largoLinea > 0) procesarLinea(linea);
      largoLinea = 0;
    } else if (c != '\r') {
      if (largoLinea < sizeof(linea) - 1) linea[largoLinea++] = c;
    }
  }
  if (largoLinea > 0 && millis() - ultimoCaracter > 200) {
    linea[largoLinea] = 0;
    procesarLinea(linea);
    largoLinea = 0;
  }
}

// Crea un numero al azar de un solo uso (RETO) y lo envia firmado.
void emitirReto() {
  char m[40];
  contadorReto++;
  snprintf(m, sizeof m, "%lu:%lu:%d", contadorReto, micros(), analogRead(A0));
  char f[9];
  firma(m, f);                       // el numero sale de la firma de datos cambiantes
  memcpy(retoActual, f, 9);
  retoVigente = true;
  retoHasta = millis() + VIDA_RETO;
  char r[24];
  snprintf(r, sizeof r, "RETO:%s", retoActual);
  enviar(r);
}

void procesarLinea(char *l) {
  Serial.print("RX: ");
  Serial.println(l);

  if (strcmp(l, "HOLA") == 0) {      // la app pide un RETO para poder dar una orden
    emitirReto();
    return;
  }

  // Formato esperado:  A:12345678*firma   (accion, dos puntos, RETO, asterisco, firma de 8 caracteres)
  char *asterisco = strrchr(l, '*');
  bool valida = false;
  if (asterisco != NULL && strlen(asterisco + 1) == 8) {
    *asterisco = 0;                  // ahora l es solo "A:12345678"
    char esperada[9];
    firma(l, esperada);
    bool firmaOk = (strcmp(esperada, asterisco + 1) == 0);
    bool formatoOk = (strlen(l) == 10 && l[1] == ':');
    bool retoOk = retoVigente && millis() < retoHasta && formatoOk && strcmp(l + 2, retoActual) == 0;
    valida = firmaOk && retoOk;
  }
  retoVigente = false;               // cada RETO sirve una sola vez

  if (!valida) {
    enviar("ERROR:NO_AUTORIZADO");
    return;
  }
  ejecutarAccion(l[0]);
}

void ejecutarAccion(char accion) {
  if (accion == 'A') {
    if (!tapaAbierta) {
      usos++;                        // la apertura desde la app tambien cuenta como un uso
      abrirContenedor();
      enviarNumero("USOS:", usos);
    }
  } else if (accion == 'R') {
    usos = 0;
    enviar("USOS:0");
  } else if (accion == 'S') {
    enviarNumero("USOS:", usos);
    enviarNivel();
  } else {
    enviar("ERROR:COMANDO_INVALIDO");
  }
}
