import { peticion } from "../../../shared/servicios/http.js";
import { conTitulo, formatDueDate, LoanError } from "./loans.js";

const ESTADOS = ["ACTIVO", "VENCIDO", "DEVUELTO"];
const ORDENES = ["fechaPrestamo,asc", "fechaPrestamo,desc", "fechaDevolucion,asc", "fechaDevolucion,desc"];
const idValido = (id) => Number.isSafeInteger(id) && id > 0;
const textoValido = (texto) => typeof texto === "string" && texto.trim().length > 0;
const fechaValida = (fecha) => typeof fecha === "string" && Boolean(formatDueDate(fecha));

function esPrestamo(prestamo) {
  return prestamo && idValido(prestamo.id) && idValido(prestamo.usuarioId) &&
    (prestamo.estudianteNombre === null || textoValido(prestamo.estudianteNombre)) &&
    (prestamo.estudianteEmail === null || textoValido(prestamo.estudianteEmail)) &&
    idValido(prestamo.libroId) && (prestamo.titulo === null || textoValido(prestamo.titulo)) &&
    idValido(prestamo.ejemplarId) && textoValido(prestamo.ejemplarCodigo) &&
    fechaValida(prestamo.fechaPrestamo) && fechaValida(prestamo.fechaVencimiento) &&
    ESTADOS.includes(prestamo.estado) && (prestamo.estado === "DEVUELTO"
      ? fechaValida(prestamo.fechaDevolucion) : prestamo.fechaDevolucion === null);
}

function esPagina(pagina, estado, page, size) {
  return pagina && Array.isArray(pagina.content) && pagina.content.every(esPrestamo) &&
    (estado === "TODOS" || pagina.content.every((prestamo) => prestamo.estado === estado)) &&
    new Set(pagina.content.map((prestamo) => prestamo.id)).size === pagina.content.length &&
    pagina.page === page && pagina.size === size &&
    Number.isSafeInteger(pagina.totalElements) && pagina.totalElements >= 0 &&
    Number.isSafeInteger(pagina.totalPages) && pagina.totalPages >= 0 &&
    pagina.content.length <= size && pagina.content.length <= pagina.totalElements &&
    pagina.totalPages === Math.ceil(pagina.totalElements / size);
}

/**
 * US13 (#139): GET /api/prestamos a través del cliente común del Gateway.
 * Contrato de la API de #138: docs/contrato-prestamos.md y frontend/README.md.
 * VENCIDO es un estado de consulta calculado por el servidor, no por el reloj del navegador.
 */
export async function getSupervisedLoans({ estado = "TODOS", page = 0, size = 20, sort = "fechaPrestamo,desc", signal } = {}) {
  if (!["TODOS", ...ESTADOS].includes(estado) || !Number.isSafeInteger(page) || page < 0 ||
      !Number.isSafeInteger(size) || size < 1 || size > 100 || !ORDENES.includes(sort)) {
    throw new LoanError("Los filtros de supervisión no son válidos.");
  }

  const params = new URLSearchParams();
  if (estado !== "TODOS") params.set("estado", estado);
  params.set("page", page);
  params.set("size", size);
  params.set("sort", sort);

  const pagina = await peticion(`/prestamos?${params}`, {
    signal,
    esperado: 200,
    valido: (body) => esPagina(body, estado, page, size),
    Error: LoanError,
    mensajes: {
      400: "Los filtros de supervisión no son válidos.",
      403: "Solo bibliotecarios y administradores pueden supervisar los préstamos.",
      404: "La supervisión de préstamos todavía no está disponible. Inténtalo más tarde.",
      405: "La supervisión de préstamos todavía no está disponible. Inténtalo más tarde.",
      formato: "La respuesta de supervisión de préstamos no tiene el formato esperado.",
      otro: "No se han podido cargar los préstamos de la biblioteca.",
    },
  });
  return { ...pagina, content: pagina.content.map(conTitulo) };
}
