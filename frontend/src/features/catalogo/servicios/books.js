import { ApiError, peticion } from "../../../shared/servicios/http.js";

export class CatalogError extends ApiError {
  name = "CatalogError";
}

function isBook(book) {
  return (
    book &&
    Number.isSafeInteger(book.id) &&
    book.id > 0 &&
    typeof book.titulo === "string" &&
    book.titulo.trim().length > 0 &&
    typeof book.autor === "string" &&
    book.autor.trim().length > 0 &&
    typeof book.disponible === "boolean"
  );
}

function isBookPage(page) {
  return (
    page !== null &&
    typeof page === "object" &&
    !Array.isArray(page) &&
    Array.isArray(page.content) &&
    page.content.every(isBook) &&
    new Set(page.content.map((book) => book.id)).size === page.content.length &&
    Number.isSafeInteger(page.page) && page.page >= 0 &&
    Number.isSafeInteger(page.size) && page.size > 0 &&
    Number.isSafeInteger(page.totalElements) && page.totalElements >= 0 &&
    Number.isSafeInteger(page.totalPages) && page.totalPages >= 0 &&
    page.content.length <= page.size &&
    page.content.length <= page.totalElements &&
    page.totalPages === Math.ceil(page.totalElements / page.size)
  );
}

function isCategoryList(categories) {
  return Array.isArray(categories) &&
    categories.every((category) => typeof category === "string" && category.trim().length > 0);
}

const OPCIONES = {
  esperado: 200,
  Error: CatalogError,
  mensajes: {
    400: "Parámetro de búsqueda no válido.",
    403: "No tienes permiso para consultar el catálogo.",
    404: "El servicio de catálogo todavía no está disponible.",
    formato: "La respuesta del catálogo no tiene el formato esperado.",
    otro: "No se ha podido cargar el catálogo. Inténtalo más tarde.",
  },
};

/** GET /api/libros: búsqueda paginada con filtros (los vacíos no se envían). */
export async function getBooks({ q, categoria, vista, page, size, sort, signal } = {}) {
  const params = new URLSearchParams();
  for (const [name, value] of Object.entries({ q, categoria, vista, page, size, sort })) {
    if (value === undefined || value === null) continue;
    const text = String(value).trim();
    if (text !== "") params.set(name, text);
  }
  const query = params.toString();
  return peticion(query ? `/libros?${query}` : "/libros", { ...OPCIONES, signal, valido: isBookPage });
}

/** GET /api/libros/categorias */
export async function getCategories({ signal } = {}) {
  return peticion("/libros/categorias", { ...OPCIONES, signal, valido: isCategoryList });
}
