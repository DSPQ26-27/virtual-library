import { ApiError, peticion } from "../../../shared/servicios/http.js";

export const TIPOS_AVISO = {
  PRESTAMO_REALIZADO: "Préstamo realizado", VENCIMIENTO_PROXIMO: "Próximo vencimiento",
  DEVOLUCION_REALIZADA: "Devolución registrada", RESERVA_DISPONIBLE: "Reserva disponible",
};
const OPCIONES = { esperado: 200, mensajes: {
  403: "Solo los estudiantes pueden consultar sus avisos.",
  404: "El aviso no existe o ya no está disponible.",
  otro: "No se ha podido completar la operación con tus avisos.",
} };
const idValido = (id) => Number.isSafeInteger(id) && id > 0;
const esAviso = (a) => a && idValido(a.id) && idValido(a.prestamoId) && Object.hasOwn(TIPOS_AVISO, a.tipo) &&
  typeof a.mensaje === "string" && a.mensaje.trim().length > 0 && a.mensaje.length <= 500 &&
  typeof a.fecha === "string" && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}/.test(a.fecha) &&
  Number.isFinite(Date.parse(a.fecha)) && typeof a.leido === "boolean";

export function getAvisos({ signal } = {}) {
  return peticion("/avisos", { ...OPCIONES, signal, valido: (lista) => Array.isArray(lista) &&
    lista.every(esAviso) && new Set(lista.map((a) => a.id)).size === lista.length });
}
export async function marcarAvisoLeido(id, { signal } = {}) {
  if (!idValido(id)) throw new ApiError("Aviso no válido.");
  return peticion(`/avisos/${id}/leido`, { ...OPCIONES, signal, method: "PATCH", esperado: 204 });
}
export function marcarTodosAvisosLeidos({ signal } = {}) {
  return peticion("/avisos/leidos", { ...OPCIONES, signal, method: "PATCH", esperado: 204 });
}

// Los préstamos y devoluciones refrescan el contador sin esperar al siguiente sondeo.
const oyentes = new Set();
export function alCambiarAvisos(oyente) { oyentes.add(oyente); return () => oyentes.delete(oyente); }
export function notificarCambioAvisos() { oyentes.forEach((oyente) => oyente()); }
