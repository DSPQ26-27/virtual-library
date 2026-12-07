import { useState } from "react";
import { registerStudent } from "../servicios/auth.js";
import { cn } from "../../../shared/lib/utils.js";
import { Button } from "../../../shared/ui/button.jsx";
import { Ayuda, Input, Label } from "../../../shared/ui/form.jsx";
import { Aviso } from "../../../shared/ui/aviso.jsx";

const MINIMO = 8;

export default function RegisterForm() {
  const [nombre, setNombre] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [enviando, setEnviando] = useState(false);
  const [error, setError] = useState("");
  const [exito, setExito] = useState("");

  function limpiarMensajes() {
    setError("");
    setExito("");
  }

  async function handleSubmit(event) {
    event.preventDefault();

    if (enviando) return;

    limpiarMensajes();

    const nombreLimpio = nombre.trim();

    if (nombreLimpio.length < 2 || nombreLimpio.length > 100) {
      setError("El nombre debe tener entre 2 y 100 caracteres.");
      return;
    }

    if (!password.trim() || password.length < MINIMO) {
      setError(
        "La contraseña debe tener al menos 8 caracteres y no puede ser solo espacios."
      );
      return;
    }

    setEnviando(true);

    try {
      await registerStudent({
        nombre: nombreLimpio,
        email,
        password,
      });

      setNombre("");
      setEmail("");
      setPassword("");
      setExito("Tu cuenta se ha creado correctamente.");
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "No se ha podido completar el registro."
      );
    } finally {
      setEnviando(false);
    }
  }

  const caracteres = Math.min(password.length, MINIMO);

  return (
    <section aria-labelledby="registro-titulo">
      <h1 id="registro-titulo" className="m-0 font-serif text-[44px] leading-[1.05] font-normal">Crear cuenta</h1>
      <p className="mt-1.5 mb-6 text-muted-foreground">Registro de estudiantes. Tardas un minuto.</p>

      <form onSubmit={handleSubmit}>
        <fieldset className="m-0 grid min-w-0 gap-4 border-0 p-0" disabled={enviando}>
          <legend className="sr-only">Datos de la cuenta</legend>

          <div>
            <Label htmlFor="registro-nombre" className="mb-1.5">Nombre</Label>
            <Input
              id="registro-nombre"
              name="nombre"
              type="text"
              autoComplete="name"
              minLength={2}
              maxLength={100}
              value={nombre}
              onChange={(event) => {
                setNombre(event.target.value);
                limpiarMensajes();
              }}
              required
            />
          </div>

          <div>
            <Label htmlFor="registro-email" className="mb-1.5">Correo electrónico</Label>
            <Input
              id="registro-email"
              name="email"
              type="email"
              autoComplete="email"
              maxLength={254}
              value={email}
              onChange={(event) => {
                setEmail(event.target.value);
                limpiarMensajes();
              }}
              required
            />
          </div>

          <div>
            <Label htmlFor="registro-password" className="mb-1.5">Contraseña</Label>
            <Input
              id="registro-password"
              name="password"
              type="password"
              autoComplete="new-password"
              minLength={MINIMO}
              aria-describedby="registro-password-ayuda"
              value={password}
              onChange={(event) => {
                setPassword(event.target.value);
                limpiarMensajes();
              }}
              required
            />
            <div aria-hidden="true" className="mt-2 grid grid-cols-8 gap-[3px]">
              {Array.from({ length: MINIMO }, (_, index) => (
                <span key={index} className={cn("h-1 rounded-sm", index < caracteres ? "bg-primary" : "bg-muted")} />
              ))}
            </div>
            <Ayuda id="registro-password-ayuda">
              Utiliza al menos 8 caracteres.{password && caracteres < MINIMO ? ` Llevas ${password.length}.` : ""}
            </Ayuda>
          </div>

          <Button type="submit" size="lg" className="mt-1 w-full">
            {enviando ? "Creando cuenta…" : "Crear cuenta"}
          </Button>
        </fieldset>

        <div aria-live="polite" aria-atomic="true" className="mt-4 empty:hidden">
          {exito && <Aviso tipo="exito"><p>{exito}</p></Aviso>}
        </div>

        <div role="alert" aria-atomic="true" className="mt-4 empty:hidden">
          {error && <Aviso tipo="error"><p>{error}</p></Aviso>}
        </div>
      </form>
    </section>
  );
}
