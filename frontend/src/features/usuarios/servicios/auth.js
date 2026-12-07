import { enviar } from "../../../shared/servicios/http.js";

const MENSAJES = {
  400: "Revisa los datos del formulario.",
  401: "El servidor no permite el registro en este momento.",
  403: "El servidor no permite el registro en este momento.",
  404: "El servicio de registro todavía no está disponible.",
  409: "Ya existe una cuenta con ese correo electrónico.",
};

const ETIQUETAS = { nombre: "Nombre", email: "Correo", password: "Contraseña" };

/** POST /api/auth/register: crea una cuenta de estudiante (público, sin sesión ni CSRF). */
export async function registerStudent({ nombre, email, password }) {
  const { status, body } = await enviar("/auth/register", {
    method: "POST",
    data: { nombre: nombre.trim(), email: email.trim(), password },
    csrf: false,
    credentials: "omit",
    avisar401: false,
    mensajes: { red: "No se ha podido conectar con el servicio de registro." },
  });

  if (status === 201) {
    if (body && body.id != null && typeof body.nombre === "string" && typeof body.email === "string") {
      return body;
    }
    throw new Error(
      "El servidor no ha confirmado correctamente los datos de la cuenta. " +
      "Comprueba si se creó antes de repetir el registro."
    );
  }

  if (status === 400 || status === 409) {
    const detalles = Object.entries(ETIQUETAS)
      .filter(([campo]) => typeof body?.errors?.[campo] === "string")
      .map(([campo, etiqueta]) => `${etiqueta}: ${body.errors[campo]}`);
    const mensaje = typeof body?.message === "string" ? body.message : MENSAJES[status];
    throw new Error([mensaje, ...detalles].join("\n"));
  }

  throw new Error(MENSAJES[status] || "No se ha podido completar el registro. Inténtalo más tarde.");
}
