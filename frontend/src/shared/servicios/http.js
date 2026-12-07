/**
 * Cliente HTTP único del frontend (#109). Todas las llamadas pasan por aquí:
 * - URL base configurable (VITE_API_URL; por defecto /api, que Vite o Nginx reenvían al Gateway).
 * - Cookie de sesión y cabecera CSRF en las operaciones que modifican datos.
 * - Timeout de 10 s, cancelación con AbortSignal y lectura del JSON.
 * - Errores uniformes (ApiError) y aviso único cuando la sesión caduca (401).
 */

export const API_BASE = (import.meta.env?.VITE_API_URL || "/api").replace(/\/+$/, "");
const TIEMPO_MAXIMO = 10000;

/** Textos comunes a todas las pantallas. */
export const MENSAJES = {
  sesionCaducada: "Tu sesión ha caducado. Inicia sesión de nuevo.",
  sinPermiso: "No tienes permiso para hacer esta operación.",
  demasiadasPeticiones: "Demasiadas peticiones. Espera un momento y vuelve a intentarlo.",
  servidor: "El servidor no ha podido completar la operación. Inténtalo más tarde.",
  tiempo: "El servidor tarda demasiado en responder. Inténtalo más tarde.",
  red: "No se ha podido conectar con el servidor.",
  formato: "La respuesta del servidor no tiene el formato esperado.",
  csrf: "No se ha podido preparar la operación. Inténtalo de nuevo.",
  generico: "No se ha podido completar la operación. Inténtalo más tarde.",
};

/**
 * Error de cualquier llamada a la API. status 0 = no hubo respuesta (red o timeout).
 * Cada funcionalidad tiene su subclase (LoanError, CatalogError...) solo para el nombre.
 */
export class ApiError extends Error {
  constructor(message, { status = 0, code = "", fieldErrors = {}, body = null } = {}) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
    this.fieldErrors = fieldErrors;
    this.body = body;
  }
}

// ---------- Sesión caducada ----------

const oyentesSesion = new Set();

/** Registra qué hacer cuando una petición recibe 401 (lo usa AuthProvider). Devuelve la baja. */
export function alCaducarSesion(oyente) {
  oyentesSesion.add(oyente);
  return () => oyentesSesion.delete(oyente);
}

// ---------- Petición base ----------

/**
 * Envía la petición y devuelve { status, body } sea cual sea el código HTTP.
 * Solo lanza error si no hay respuesta (red, timeout o CSRF); si cancela el llamador, relanza su AbortError.
 *
 * Opciones: method, data (se envía como JSON), signal, csrf (por defecto en todo lo que no es GET),
 * credentials ("include" o "omit"), avisar401 (false en login/me: ahí un 401 no es una sesión caducada),
 * Error (subclase de ApiError que se lanza) y mensajes { red, tiempo } para personalizar los textos.
 */
export async function enviar(ruta, {
  method = "GET", data, signal, csrf = method !== "GET", credentials = "include",
  avisar401 = true, Error: ClaseError = ApiError, mensajes = {},
} = {}) {
  const headers = { Accept: "application/json" };
  if (data !== undefined) headers["Content-Type"] = "application/json";
  if (csrf) {
    try {
      headers["X-CSRF-TOKEN"] = await csrfToken();
    } catch (error) {
      throw new ClaseError(error.message);
    }
  }

  const timeout = AbortSignal.timeout(TIEMPO_MAXIMO);
  let response;
  let text;
  try {
    response = await fetch(`${API_BASE}${ruta}`, {
      method,
      headers,
      credentials,
      cache: "no-store",
      redirect: "error",
      signal: signal ? AbortSignal.any([signal, timeout]) : timeout,
      ...(data !== undefined ? { body: JSON.stringify(data) } : {}),
    });
    text = await response.text();
  } catch (error) {
    if (signal?.aborted) throw error;
    const tardo = timeout.aborted || error?.name === "TimeoutError";
    throw new ClaseError(tardo ? mensajes.tiempo ?? MENSAJES.tiempo : mensajes.red ?? MENSAJES.red);
  }

  // Respuesta de una petición ya cancelada (obsoleta): se descarta, y su 401 no cierra la sesión.
  signal?.throwIfAborted();

  let body = null;
  try {
    body = text ? JSON.parse(text) : null;
  } catch {
    // HTML o JSON mal formado: no cumple el contrato, se trata como cuerpo vacío.
  }

  if (response.status === 401 && avisar401) oyentesSesion.forEach((oyente) => oyente());
  return { status: response.status, body };
}

/**
 * Petición completa: lanza un error uniforme si el código no es el esperado (por defecto, cualquier 2xx)
 * o si el cuerpo no pasa valido(body). Devuelve el cuerpo.
 *
 * Además de las opciones de enviar: esperado (código exacto), valido (función) y en mensajes los textos
 * propios por código ({ 403, 404, ... }), formato y otro (texto por defecto).
 */
export async function peticion(ruta, opciones = {}) {
  const { esperado, valido, Error: ClaseError = ApiError, mensajes = {} } = opciones;
  const { status, body } = await enviar(ruta, opciones);
  const correcto = esperado ? status === esperado : status >= 200 && status < 300;
  if (!correcto) throw errorHttp(status, body, { Error: ClaseError, mensajes });
  if (valido && !valido(body)) {
    throw new ClaseError(mensajes.formato ?? MENSAJES.formato, { status, body });
  }
  return body;
}

/**
 * Convierte una respuesta de error en ApiError con un mensaje uniforme:
 * 401 → sesión caducada; 403 → el texto propio de la pantalla, el del servidor o "sin permiso";
 * resto → el texto del servidor, el propio de la pantalla o uno común (429, 5xx, genérico).
 */
export function errorHttp(status, body, { Error: ClaseError = ApiError, mensajes = {} } = {}) {
  const delServidor = typeof body?.message === "string" && body.message ? body.message : "";
  let message;
  if (status === 401) {
    message = MENSAJES.sesionCaducada;
  } else if (status === 403) {
    message = mensajes[403] || delServidor || MENSAJES.sinPermiso;
  } else {
    message = delServidor || mensajes[status] ||
      (status === 429 ? MENSAJES.demasiadasPeticiones : status >= 500 ? MENSAJES.servidor : mensajes.otro || MENSAJES.generico);
  }
  return new ClaseError(message, {
    status,
    code: typeof body?.codigo === "string" ? body.codigo : "",
    fieldErrors: erroresDeCampo(body),
    body,
  });
}

/** { errors: { campo: "texto" } } del backend → solo las entradas de texto. */
function erroresDeCampo(body) {
  const errors = body?.errors;
  if (!errors || typeof errors !== "object" || Array.isArray(errors)) return {};
  return Object.fromEntries(Object.entries(errors).filter(([, value]) => typeof value === "string"));
}

/** GET /api/auth/csrf: token que el backend exige en POST, PUT y DELETE. */
export async function csrfToken() {
  const { status, body } = await enviar("/auth/csrf", { avisar401: false });
  if (status !== 200 || body?.headerName !== "X-CSRF-TOKEN" || typeof body?.token !== "string" || !body.token) {
    throw new ApiError(MENSAJES.csrf, { status });
  }
  return body.token;
}
