import { useState } from "react";
import { Link, Navigate } from "react-router";
import { useAuth } from "../sesion/AuthContext.js";
import { Button } from "../../../shared/ui/button.jsx";
import { Input, Label } from "../../../shared/ui/form.jsx";
import { Aviso } from "../../../shared/ui/aviso.jsx";

export default function LoginForm() {
  const { user, status, busy, login } = useAuth();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");

  async function handleSubmit(event) {
    event.preventDefault();

    if (busy) return;

    setError("");

    try {
      await login({ email, password });
      setPassword("");
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "No se ha podido iniciar sesión."
      );
    }
  }

  if (status === "checking") {
    return <p role="status" className="text-muted-foreground">Comprobando sesión…</p>;
  }

  if (status === "ready" && user) {
    return <Navigate to="/catalogo" replace />;
  }

  return (
    <section aria-labelledby="login-titulo">
      <h1 id="login-titulo" className="m-0 font-serif text-[44px] leading-[1.05] font-normal">Iniciar sesión</h1>
      <p className="mt-1.5 mb-6 text-muted-foreground">Entra con tu cuenta de la biblioteca.</p>

      <form onSubmit={handleSubmit}>
        <fieldset className="m-0 grid min-w-0 gap-[18px] border-0 p-0" disabled={busy}>
          <legend className="sr-only">Datos de acceso</legend>

          <div>
            <Label htmlFor="login-email" className="mb-1.5">Correo electrónico</Label>
            <Input
              id="login-email"
              name="email"
              type="email"
              autoComplete="username"
              value={email}
              onChange={(event) => {
                setEmail(event.target.value);
                setError("");
              }}
              required
            />
          </div>

          <div>
            <Label htmlFor="login-password" className="mb-1.5">Contraseña</Label>
            <Input
              id="login-password"
              name="password"
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(event) => {
                setPassword(event.target.value);
                setError("");
              }}
              required
            />
          </div>

          <Button type="submit" size="lg" className="mt-1 w-full">
            {busy ? "Accediendo…" : "Iniciar sesión"}
          </Button>
        </fieldset>

        <div role="alert" aria-atomic="true" className="mt-4 empty:hidden">
          {error && <Aviso tipo="error"><p>{error}</p></Aviso>}
        </div>
      </form>

      <p className="mt-6 text-muted-foreground">
        ¿Aún no tienes cuenta?{" "}
        <Link to="/registro" className="font-bold text-primary-text hover:text-primary">Crear cuenta</Link>
      </p>
    </section>
  );
}
