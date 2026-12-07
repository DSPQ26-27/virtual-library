import { enviar } from "../../../shared/servicios/http.js";

// En las rutas de sesión un 401 no es una sesión caducada (anónimo o credenciales incorrectas).
const SIN_AVISO = { avisar401: false };

function isUser(body) {
  return (
    body &&
    Number.isSafeInteger(body.id) &&
    body.id > 0 &&
    typeof body.nombre === "string" &&
    typeof body.email === "string" &&
    Array.isArray(body.roles) &&
    body.roles.every((role) => typeof role === "string")
  );
}

/** GET /api/auth/me: el usuario de la sesión, o null si es anónimo. */
export async function getCurrentUser() {
  const { status, body } = await enviar("/auth/me", SIN_AVISO);
  if (status === 401) return null;
  if (status === 200 && isUser(body)) return body;
  throw new Error("No se ha podido comprobar tu sesión.");
}

const MENSAJES_LOGIN = {
  401: "Correo o contraseña incorrectos.",
  400: "Revisa el correo y la contraseña.",
  403: "No se ha podido validar la solicitud. Inténtalo de nuevo.",
  429: "Demasiados intentos. Espera antes de volver a intentarlo.",
};

export async function login({ email, password }) {
  const { status, body } = await enviar("/auth/login", {
    ...SIN_AVISO,
    method: "POST",
    data: { email: email.trim(), password },
  });
  if (status === 200 && isUser(body)) return body;
  throw new Error(MENSAJES_LOGIN[status] || "No se ha podido iniciar sesión.");
}

export async function logout() {
  const { status } = await enviar("/auth/logout", { ...SIN_AVISO, method: "POST" });
  if (status !== 204 && status !== 401) {
    throw new Error("No se ha podido cerrar la sesión. Inténtalo de nuevo.");
  }
}
