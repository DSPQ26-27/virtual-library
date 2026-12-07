import { ApiError, peticion } from "../../../shared/servicios/http.js";

export class EjemplaresError extends ApiError {
  name = "EjemplaresError";
}

const ESTADOS = ["DISPONIBLE", "PRESTADO"];

export function validateEjemplar({ codigo, estado } = {}) {
  const errors = {};
  const code = typeof codigo === "string" ? codigo.trim() : "";
  if (!code) errors.codigo = "El código es obligatorio.";
  else if (code.length > 50) errors.codigo = "El código no puede superar 50 caracteres.";
  if (!ESTADOS.includes(estado)) errors.estado = "Selecciona un estado válido.";
  return errors;
}

function isEjemplar(value) {
  return value !== null && typeof value === "object" &&
    Number.isSafeInteger(value.id) && value.id > 0 &&
    typeof value.codigo === "string" && value.codigo.trim().length > 0 &&
    value.codigo.length <= 50 && ESTADOS.includes(value.estado) &&
    typeof value.activo === "boolean";
}

function isListado(value) {
  return value !== null && typeof value === "object" &&
    Array.isArray(value.ejemplares) && value.ejemplares.every(isEjemplar) &&
    new Set(value.ejemplares.map((item) => item.id)).size === value.ejemplares.length &&
    Number.isSafeInteger(value.total) && value.total === value.ejemplares.length &&
    Number.isSafeInteger(value.disponibles) &&
    value.disponibles === value.ejemplares.filter((item) => item.activo && item.estado === "DISPONIBLE").length;
}

const OPCIONES = {
  Error: EjemplaresError,
  mensajes: {
    400: "Revisa los datos del ejemplar.",
    403: "No tienes permiso para gestionar los ejemplares.",
    404: "El libro o el ejemplar no existe.",
    409: "No se ha podido guardar el ejemplar. Revisa sus datos.",
  },
};

const ruta = (libroId, ejemplarId) => `/libros/${encodeURIComponent(libroId)}/ejemplares` +
  (ejemplarId === undefined ? "" : `/${encodeURIComponent(ejemplarId)}`);

export function getEjemplares(libroId, { signal } = {}) {
  return peticion(ruta(libroId), { ...OPCIONES, signal, esperado: 200, valido: isListado });
}

export function createEjemplar(libroId, datos) {
  return peticion(ruta(libroId), { ...OPCIONES, method: "POST", data: datos, esperado: 201, valido: isEjemplar });
}

export function updateEjemplar(libroId, ejemplarId, datos) {
  return peticion(ruta(libroId, ejemplarId), { ...OPCIONES, method: "PUT", data: datos, esperado: 200, valido: isEjemplar });
}

export async function retireEjemplar(libroId, ejemplarId) {
  await peticion(ruta(libroId, ejemplarId), { ...OPCIONES, method: "DELETE", esperado: 204 });
}
