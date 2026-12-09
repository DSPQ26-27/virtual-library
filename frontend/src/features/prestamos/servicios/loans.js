import { ApiError, peticion } from "../../../shared/servicios/http.js";
import { notificarCambioAvisos } from "./avisos.js";

/** Error de préstamos, con el código (code) que envía el backend. */
export class LoanError extends ApiError {
  name = "LoanError";
}

/** Texto que se muestra si Catálogo no responde y el backend envía el título como null. */
export const TITULO_NO_DISPONIBLE = "Título no disponible";

/** Sustituye un título null (datos incompletos) por un texto visible; no modifica el original. */
export function conTitulo(item) {
  return item.titulo === null ? { ...item, titulo: TITULO_NO_DISPONIBLE } : item;
}

/** Comprueba que la respuesta tiene los datos que va a mostrar la pantalla. */
function isLoan(loan) {
  return (
    loan !== null && typeof loan === "object" &&
    Number.isSafeInteger(loan.id) && Number.isSafeInteger(loan.libroId) &&
    (typeof loan.titulo === "string" || loan.titulo === null) && typeof loan.ejemplarCodigo === "string" &&
    typeof loan.fechaVencimiento === "string" && loan.estado === "ACTIVO"
  );
}

/** POST /api/prestamos: pide un libro; el backend elige el ejemplar (US07). */
export async function requestLoan(libroId) {
  const prestamo = await peticion("/prestamos", {
    method: "POST",
    data: { libroId },
    esperado: 201,
    valido: isLoan,
    Error: LoanError,
    mensajes: {
      400: "Revisa los datos del préstamo.",
      403: "Solo los estudiantes pueden pedir préstamos.",
      404: "El libro no existe.",
      409: "No se ha podido realizar el préstamo.",
      otro: "No se ha podido completar el préstamo. Inténtalo más tarde.",
    },
  });
  notificarCambioAvisos();
  return conTitulo(prestamo);
}

/** "2026-12-17T12:40:00" → "17/12/2026" (sin pasar por zonas horarias). */
export function formatDueDate(iso) {
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(typeof iso === "string" ? iso : "");
  return match ? `${match[3]}/${match[2]}/${match[1]}` : "";
}

function isListedLoan(loan, estado) {
  return loan && typeof loan === "object" &&
    Number.isSafeInteger(loan.id) && loan.id > 0 &&
    Number.isSafeInteger(loan.libroId) && loan.libroId > 0 &&
    (loan.titulo === null || (typeof loan.titulo === "string" && loan.titulo.trim().length > 0)) &&
    typeof loan.fechaPrestamo === "string" && Boolean(formatDueDate(loan.fechaPrestamo)) &&
    typeof loan.fechaVencimiento === "string" && Boolean(formatDueDate(loan.fechaVencimiento)) &&
    Number.isInteger(loan.numeroRenovaciones) && loan.numeroRenovaciones >= 0 && loan.numeroRenovaciones <= 2 &&
    loan.estado === estado && (estado === "DEVUELTO" ?
      typeof loan.fechaDevolucion === "string" && Boolean(formatDueDate(loan.fechaDevolucion)) : loan.fechaDevolucion == null);
}

function isLoanList(data) {
  return Boolean(data) && Array.isArray(data.activos) && Array.isArray(data.historial) &&
    data.activos.every((loan) => isListedLoan(loan, "ACTIVO")) &&
    data.historial.every((loan) => loan && ["DEVUELTO", "CANCELADO"].includes(loan.estado) && isListedLoan(loan, loan.estado));
}

/** GET /api/prestamos/mios: préstamos del estudiante de la sesión, con cancelación opcional. */
export async function getMyLoans({ signal } = {}) {
  const data = await peticion("/prestamos/mios", {
    signal,
    esperado: 200,
    valido: isLoanList,
    Error: LoanError,
    mensajes: {
      403: "No tienes permiso para consultar tus préstamos.",
      formato: "La respuesta de préstamos no tiene el formato esperado.",
      otro: "No se han podido cargar tus préstamos.",
    },
  });
  return { ...data, activos: data.activos.map(conTitulo), historial: data.historial.map(conTitulo) };
}

/** Devoluciones y renovaciones: si no hay respuesta, el resultado es incierto y se comprueba después. */
async function updateLoan(prestamoId, operacion) {
  if (!Number.isSafeInteger(prestamoId) || prestamoId <= 0) throw new LoanError("Préstamo no válido.");
  const renovacion = operacion === "renovacion";
  const nombre = renovacion ? "renovación" : "devolución";
  const valido = (body) => body?.id === prestamoId && (renovacion
    ? body?.estado === "ACTIVO" && Boolean(formatDueDate(body.fechaVencimiento)) &&
      Number.isInteger(body.numeroRenovaciones) && body.numeroRenovaciones >= 1 && body.numeroRenovaciones <= 2
    : body?.estado === "DEVUELTO" && Boolean(formatDueDate(body.fechaDevolucion)));

  return peticion(`/prestamos/${prestamoId}/${operacion}`, {
    method: "POST",
    esperado: 200,
    valido,
    Error: LoanError,
    mensajes: {
      403: `No se ha podido autorizar la ${nombre}.`,
      404: "El préstamo no existe o ya no está disponible.",
      409: renovacion ? "No se puede renovar este préstamo." : "Este préstamo ya ha sido devuelto.",
      formato: `No se pudo confirmar la respuesta de ${nombre}.`,
      otro: `No se ha podido confirmar la ${nombre}.`,
      red: `No se ha podido confirmar la ${nombre}. Comprobaremos su estado.`,
      tiempo: `La ${nombre} ha tardado demasiado; comprobaremos su estado.`,
    },
  });
}

export async function returnLoan(prestamoId) {
  const resultado = await updateLoan(prestamoId, "devolucion");
  notificarCambioAvisos();
  return resultado;
}

export function renewLoan(prestamoId) {
  return updateLoan(prestamoId, "renovacion");
}
