import { peticion } from "../../../shared/servicios/http.js";

const RUTA = "/prestamos/estadisticas";
const entero = (n, minimo = 0) => Number.isSafeInteger(n) && n >= minimo;
const OPCIONES = { esperado: 200, mensajes: {
  403: "Solo bibliotecarios y administradores pueden consultar las estadísticas.",
  formato: "Las estadísticas recibidas no tienen el formato esperado.",
  otro: "No se han podido cargar las estadísticas de la biblioteca.",
} };

export function getResumenEstadisticas({ signal } = {}) {
  return peticion(`${RUTA}/resumen`, { ...OPCIONES, signal,
    valido: (r) => r && entero(r.activos) && entero(r.vencidos) });
}

export function getLibrosMasPrestados({ signal } = {}) {
  return peticion(`${RUTA}/libros-mas-prestados`, { ...OPCIONES, signal,
    valido: (r) => r && Array.isArray(r.libros) && r.libros.length <= 10 &&
      typeof r.datosIncompletos === "boolean" && r.libros.every((l) => l && entero(l.libroId, 1) &&
        entero(l.totalPrestamos, 1) && (l.titulo === null ? r.datosIncompletos :
          typeof l.titulo === "string" && l.titulo.trim().length > 0)) &&
      new Set(r.libros.map((l) => l.libroId)).size === r.libros.length });
}
