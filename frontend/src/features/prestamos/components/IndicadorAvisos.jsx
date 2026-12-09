import { NavLink } from "react-router";
import { Bell } from "lucide-react";
import { useAvisos } from "../hooks/AvisosContext.js";

export default function IndicadorAvisos() {
  const { noLeidos, error } = useAvisos();
  const texto = error ? "no disponibles" : noLeidos === null ? "cargando" : `${noLeidos} sin leer`;
  return <NavLink to="/mis-avisos" aria-label={`Mis avisos, ${texto}`} title={`Mis avisos, ${texto}`}
    className="inline-flex h-9 shrink-0 items-center gap-1.5 rounded-full px-2 text-sm font-bold no-underline hover:bg-muted">
    <Bell aria-hidden="true" className="size-4" />
    <span className="hidden lg:inline">Avisos</span>
    <span aria-hidden="true" className="min-w-5 rounded-full bg-primary px-1.5 text-center text-xs leading-5 text-primary-foreground">
      {error ? "!" : noLeidos ?? "…"}
    </span>
  </NavLink>;
}
