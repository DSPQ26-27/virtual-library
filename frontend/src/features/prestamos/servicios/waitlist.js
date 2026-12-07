import { ApiError, peticion } from "../../../shared/servicios/http.js";
import { conTitulo } from "./loans.js";

export class WaitlistError extends ApiError {
  name = "WaitlistError";
}

function isRequest(item) {
  return item && Number.isSafeInteger(item.id) && item.id > 0 &&
    Number.isSafeInteger(item.libroId) && item.libroId > 0 &&
    (typeof item.titulo === "string" || item.titulo === null) && typeof item.fechaSolicitud === "string" &&
    ["PENDIENTE", "ASIGNADA", "CANCELADA"].includes(item.estado);
}

// Si no hay respuesta, no se sabe si la operación se hizo: se pide comprobarlo en Mis reservas.
const SIN_CONFIRMAR = "No se pudo confirmar la operación. Actualiza Mis reservas para comprobar su estado.";
const OPCIONES = {
  Error: WaitlistError,
  mensajes: {
    formato: "La respuesta de reservas no tiene el formato esperado.",
    otro: "No se pudo completar la operación.",
    red: SIN_CONFIRMAR,
    tiempo: SIN_CONFIRMAR,
  },
};

/** POST /api/espera: apuntarse a la lista de espera de un libro sin ejemplares libres. */
export async function joinWaitlist(libroId) {
  return conTitulo(await peticion("/espera", { ...OPCIONES, method: "POST", data: { libroId }, valido: isRequest }));
}

/** GET /api/espera/mias */
export async function getMyWaitlist({ signal } = {}) {
  const lista = await peticion("/espera/mias", {
    ...OPCIONES, signal, valido: (body) => Array.isArray(body) && body.every(isRequest),
  });
  return lista.map(conTitulo);
}

/** POST /api/espera/{id}/cancelacion */
export async function cancelWaitlist(id) {
  return conTitulo(await peticion(`/espera/${id}/cancelacion`, { ...OPCIONES, method: "POST", valido: isRequest }));
}
