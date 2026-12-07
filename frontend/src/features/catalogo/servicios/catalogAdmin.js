import { ApiError, peticion } from "../../../shared/servicios/http.js";

/** Error de la gestión del catálogo, con los mensajes por campo (fieldErrors) que envía el backend. */
export class CatalogAdminError extends ApiError {
  name = "CatalogAdminError";
}

function isBookDetail(book) {
  return (
    book !== null && typeof book === "object" &&
    Number.isSafeInteger(book.id) && book.id > 0 &&
    typeof book.titulo === "string" && typeof book.autor === "string" &&
    typeof book.retirado === "boolean"
  );
}

const OPCIONES = {
  Error: CatalogAdminError,
  mensajes: {
    400: "Revisa los datos del libro.",
    403: "No tienes permiso para gestionar el catálogo.",
    404: "El libro no existe.",
    409: "Ya existe un libro con ese ISBN.",
  },
};

const ruta = (id) => `/libros/${encodeURIComponent(id)}`;

export function getBook(id, { signal } = {}) {
  return peticion(ruta(id), { ...OPCIONES, signal, esperado: 200, valido: isBookDetail });
}

export function createBook(book) {
  return peticion("/libros", { ...OPCIONES, method: "POST", data: book, esperado: 201, valido: isBookDetail });
}

export function updateBook(id, book) {
  return peticion(ruta(id), { ...OPCIONES, method: "PUT", data: book, esperado: 200, valido: isBookDetail });
}

export async function retireBook(id) {
  await peticion(ruta(id), { ...OPCIONES, method: "DELETE", esperado: 204 });
}
