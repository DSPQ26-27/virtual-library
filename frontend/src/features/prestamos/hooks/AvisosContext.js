import { createContext, useContext } from "react";

export const AvisosContext = createContext(null);
export function useAvisos() {
  const contexto = useContext(AvisosContext);
  if (!contexto) throw new Error("useAvisos necesita AvisosProvider.");
  return contexto;
}
