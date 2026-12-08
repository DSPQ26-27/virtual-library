import { useState } from "react";
import { RotateCw, Search } from "lucide-react";
import { useAuth } from "../sesion/AuthContext.js";
import { useAdministracionUsuarios } from "../hooks/useAdministracionUsuarios.js";
import { ROLES_USUARIO } from "../servicios/administracion.js";
import { cn } from "../../../shared/lib/utils.js";
import { Aviso } from "../../../shared/ui/aviso.jsx";
import { Button } from "../../../shared/ui/button.jsx";
import { Input, Label, Select } from "../../../shared/ui/form.jsx";
import { CabeceraPagina } from "../../../shared/ui/pagina.jsx";

function CuentaUsuario({ cuenta, propia, ocupado, guardar }) {
  const [rol, setRol] = useState(cuenta.rol);
  const [confirmando, setConfirmando] = useState(false);
  const accion = cuenta.activo ? "desactivar" : "activar";
  return (
    <article aria-labelledby={`cuenta-${cuenta.id}`} className="min-w-0 rounded-[14px] border border-border bg-card p-4 sm:p-5">
      <header className="mb-4 flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0 flex-1">
          <h2 id={`cuenta-${cuenta.id}`} className="m-0 text-lg font-bold break-words">{cuenta.nombre}</h2>
          <p className="mt-1 mb-0 text-sm break-all text-muted-foreground">{cuenta.email}</p>
          <p className="mt-1 mb-0 text-sm text-muted-foreground">Rol actual: {ROLES_USUARIO[cuenta.rol]}</p>
        </div>
        <span className={cn("rounded-full px-3 py-1 text-[13px] font-bold",
          cuenta.activo ? "bg-success-surface text-success-text" : "bg-muted text-muted-foreground")}>
          {cuenta.activo ? "Activa" : "Desactivada"}
        </span>
      </header>
      {propia && <p className="text-[13px] text-primary-text">Tu cuenta: no puedes desactivarte ni cambiar tu propio rol.</p>}
      <fieldset disabled={ocupado || propia} className="m-0 grid min-w-0 gap-4 border-0 p-0">
        <legend className="sr-only">Gestionar cuenta de {cuenta.nombre}</legend>
        <div className="min-w-0">
          <Label htmlFor={`rol-${cuenta.id}`} className="mb-2">Rol<span className="sr-only"> de {cuenta.nombre}</span></Label>
          <div className="flex flex-wrap gap-2">
            <div className="min-w-0 flex-[1_1_160px]">
              <Select id={`rol-${cuenta.id}`} value={rol} onChange={(event) => setRol(event.target.value)}>
                {Object.entries(ROLES_USUARIO).map(([valor, texto]) => <option key={valor} value={valor}>{texto}</option>)}
              </Select>
            </div>
            <Button variant="secondary" disabled={rol === cuenta.rol} onClick={() => guardar(cuenta, "rol", rol)}>Guardar rol</Button>
          </div>
        </div>
        {confirmando ? (
          <div role="group" aria-label={`Confirmar ${accion} cuenta de ${cuenta.nombre}`} className="min-w-0 rounded-xl border border-border p-3">
            <p className="mt-0 text-sm break-words">¿{cuenta.activo ? "Desactivar" : "Activar"} la cuenta de «{cuenta.nombre}»?
              {cuenta.activo ? " No podrá iniciar sesión. Se conservarán sus préstamos e historial." : " Podrá volver a iniciar sesión."}</p>
            <div className="flex flex-wrap gap-2">
              <Button variant={cuenta.activo ? "destructive" : "default"} size="sm" onClick={() => guardar(cuenta, "activo", !cuenta.activo)}>Sí, {accion}</Button>
              <Button variant="ghost" size="sm" onClick={() => setConfirmando(false)}>Cancelar</Button>
            </div>
          </div>
        ) : (
          <Button variant="outline" className="justify-self-start" aria-label={`${cuenta.activo ? "Desactivar" : "Activar"} cuenta de ${cuenta.nombre}`}
            onClick={() => setConfirmando(true)}>{cuenta.activo ? "Desactivar cuenta" : "Activar cuenta"}</Button>
        )}
      </fieldset>
    </article>
  );
}

export default function AdministracionUsuariosPage() {
  const { user } = useAuth();
  const { consulta, datos, error, cargando, recargar, ocupado, mensaje, guardar, buscar, irPagina } = useAdministracionUsuarios();
  const [texto, setTexto] = useState("");
  const bloqueado = cargando || ocupado;
  return (
    <section aria-labelledby="usuarios-titulo">
      <CabeceraPagina id="usuarios-titulo" titulo="Administración de usuarios" acciones={
        <Button variant="outline" size="sm" disabled={bloqueado} onClick={recargar}><RotateCw aria-hidden="true" />Actualizar</Button>
      }><p>Gestiona las cuentas, sus roles y el acceso a la biblioteca.</p></CabeceraPagina>

      <form role="search" className="mb-6 rounded-[14px] border border-border bg-card p-4 sm:p-5"
        onSubmit={(event) => { event.preventDefault(); if (!ocupado) buscar(texto); }}>
        <Label htmlFor="usuarios-busqueda" className="mb-2">Buscar por nombre o correo</Label>
        <div className="flex flex-wrap gap-3">
          <Input id="usuarios-busqueda" type="search" maxLength={254} value={texto} disabled={ocupado}
            className="flex-[1_1_240px]" onChange={(event) => setTexto(event.target.value)} />
          <Button type="submit" disabled={ocupado}><Search aria-hidden="true" />Buscar</Button>
          {consulta.q && <Button variant="ghost" disabled={ocupado} onClick={() => { setTexto(""); buscar(""); }}>Limpiar búsqueda</Button>}
        </div>
      </form>

      {mensaje && <Aviso tipo={mensaje.tipo} role={mensaje.tipo === "error" ? "alert" : "status"} className="mb-4 break-words"><p>{mensaje.texto}</p></Aviso>}
      {error && <Aviso tipo="error" className="mb-4 break-words"><p role="alert">{error}</p>
        <Button variant="outline" size="sm" className="mt-3" onClick={recargar}>Reintentar</Button></Aviso>}
      <div aria-busy={bloqueado}>
        <p role="status" className="mb-4 text-sm text-muted-foreground empty:hidden">
          {ocupado ? "Guardando cambios…" : cargando ? "Cargando usuarios…" : datos
            ? `${datos.totalElements} ${datos.totalElements === 1 ? "usuario encontrado" : "usuarios encontrados"}.` : ""}
        </p>
        {datos && !cargando && (datos.content.length ? (
          <ul aria-label="Usuarios de la biblioteca" className="m-0 grid list-none gap-4 p-0 lg:grid-cols-2">
            {datos.content.map((cuenta) => <li key={cuenta.id} className="min-w-0">
              <CuentaUsuario cuenta={cuenta} propia={cuenta.id === user.id} ocupado={ocupado} guardar={guardar} />
            </li>)}
          </ul>
        ) : <p className="rounded-[14px] border border-dashed border-border px-5 py-8 text-center text-muted-foreground">
          {consulta.q ? "No hay usuarios que coincidan con la búsqueda." : "No hay usuarios registrados."}
        </p>)}
      </div>
      {datos && !cargando && datos.totalPages > 0 && <nav aria-label="Paginación de usuarios" className="mt-8 flex flex-wrap items-center justify-center gap-3">
        <Button variant="outline" disabled={ocupado || datos.page === 0} onClick={() => irPagina(datos.page - 1)}>Anterior</Button>
        <span className="text-sm font-semibold">Página {datos.page + 1} de {datos.totalPages}</span>
        <Button variant="outline" disabled={ocupado || datos.page + 1 >= datos.totalPages} onClick={() => irPagina(datos.page + 1)}>Siguiente</Button>
      </nav>}
    </section>
  );
}
