// Plazos de préstamo calculados por días de calendario, sin pasar por zonas horarias:
// "2026-12-17T12:40:00" y "2026-12-17" son el mismo día.

const MESES = ["ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sept", "oct", "nov", "dic"];

/** "2026-12-17T12:40:00" → número de días desde 1970 (o null si no es una fecha). */
function diaDe(iso) {
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(typeof iso === "string" ? iso : "");
  return match ? Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])) / 86_400_000 : null;
}

/** Fecha de hoy en el navegador como "AAAA-MM-DD". */
export function hoyISO(ahora = new Date()) {
  const mes = String(ahora.getMonth() + 1).padStart(2, "0");
  const dia = String(ahora.getDate()).padStart(2, "0");
  return `${ahora.getFullYear()}-${mes}-${dia}`;
}

/** Días que faltan hasta la fecha (negativo si ya pasó; null si no es una fecha). */
export function diasHasta(iso, hoy = hoyISO()) {
  const destino = diaDe(iso);
  const origen = diaDe(hoy);
  return destino === null || origen === null ? null : destino - origen;
}

/** "AAAA-MM-DD" + n días. */
export function sumarDias(iso, dias) {
  const dia = diaDe(iso);
  if (dia === null) return "";
  return new Date((dia + dias) * 86_400_000).toISOString().slice(0, 10);
}

/** "2027-01-06" → "6 ene 2027" (o "6 ene" sin año). */
export function fechaCorta(iso, { conAnio = true } = {}) {
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(typeof iso === "string" ? iso : "");
  if (!match) return "";
  const texto = `${Number(match[3])} ${MESES[Number(match[2]) - 1]}`;
  return conAnio ? `${texto} ${match[1]}` : texto;
}

/**
 * Situación de un préstamo activo según su vencimiento.
 * vencido: ya pasó la fecha; pronto: vence en 3 días o menos; normal: el resto.
 */
export function plazoPrestamo(prestamo, hoy = hoyISO()) {
  const dias = diasHasta(prestamo?.fechaVencimiento, hoy);
  const inicio = diaDe(prestamo?.fechaPrestamo);
  const fin = diaDe(prestamo?.fechaVencimiento);
  const total = inicio !== null && fin !== null && fin > inicio ? fin - inicio : 30;
  const transcurrido = dias === null ? 0 : Math.min(1, Math.max(0, (total - dias) / total));
  const estado = dias === null ? "normal" : dias < 0 ? "vencido" : dias <= 3 ? "pronto" : "normal";
  return { dias, estado, progreso: Math.round(transcurrido * 100) };
}

/** Texto del contador: "2 días", "1 día", "hoy", "hace 3 días". */
export function textoPlazo(dias) {
  if (dias === null) return "";
  if (dias === 0) return "Vence hoy";
  const n = Math.abs(dias);
  const unidad = n === 1 ? "día" : "días";
  return dias > 0 ? `${n} ${unidad}` : `Venció hace ${n} ${unidad}`;
}
