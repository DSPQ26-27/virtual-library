import MisPrestamosPage from "./MisPrestamosPage.jsx";
import MisReservasPage from "./MisReservasPage.jsx";

export default function MiBibliotecaPage() {
  return (
    <section aria-labelledby="mi-biblioteca-titulo" className="grid gap-12">
      <h1 id="mi-biblioteca-titulo" className="sr-only">Mi biblioteca</h1>
      <MisPrestamosPage embebida />
      <div className="border-t border-border pt-10">
        <MisReservasPage embebida />
      </div>
    </section>
  );
}
