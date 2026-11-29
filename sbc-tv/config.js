// Configuración de SBC TV.
// FUENTE puede ser:
//   - "canales.json"                      (archivo incluido en la app)
//   - una URL a un JSON con el mismo formato
//   - una URL a una lista .m3u / .m3u8 (formato #EXTM3U)
var SBC_CONFIG = {
  FUENTE: "canales.json",

  // Segundos sin video antes de reintentar la señal.
  REINTENTO_SEG: 8,

  // Abrir el último canal visto al iniciar.
  RECORDAR_CANAL: true
};
