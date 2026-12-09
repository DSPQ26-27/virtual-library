import { Link, Navigate, Route, Routes } from "react-router";
import { useAuth } from "../features/usuarios/sesion/AuthContext.js";
import LoginForm from "../features/usuarios/components/LoginForm.jsx";
import CatalogPage from "../features/catalogo/components/CatalogPage.jsx";
import EjemplaresPage from "../features/catalogo/components/EjemplaresPage.jsx";
import LibroPage from "../features/catalogo/components/LibroPage.jsx";
import RutaProtegida from "../features/usuarios/components/RutaProtegida.jsx";
import RegisterForm from "../features/usuarios/components/RegisterForm.jsx";
import AdministracionUsuariosPage from "../features/usuarios/components/AdministracionUsuariosPage.jsx";
import BookForm from "../features/catalogo/components/BookForm.jsx";
import MisPrestamosPage from "../features/prestamos/components/MisPrestamosPage.jsx";
import MisReservasPage from "../features/prestamos/components/MisReservasPage.jsx";
import MisAvisosPage from "../features/prestamos/components/MisAvisosPage.jsx";
import MiBibliotecaPage from "../features/prestamos/components/MiBibliotecaPage.jsx";
import SupervisionPrestamosPage from "../features/prestamos/components/SupervisionPrestamosPage.jsx";
import ConfiguracionPrestamosPage from "../features/prestamos/components/ConfiguracionPrestamosPage.jsx";
import EstadisticasPage from "../features/prestamos/components/EstadisticasPage.jsx";
import { AppLayout, AuthLayout } from "./Layouts.jsx";
import { PanelMensaje } from "../shared/ui/pagina.jsx";

function App() {
  const { user, status } = useAuth();
  const authenticated = status === "ready" && user !== null;

  return (
    <Routes>
      <Route path="/" element={<Navigate to="/login" replace />} />

      <Route path="/login" element={<AuthLayout><LoginForm /></AuthLayout>} />

      <Route
        path="/registro"
        element={
          authenticated
            ? <Navigate to="/catalogo" replace />
            : (
              <AuthLayout pie={<>¿Ya tienes cuenta? <Link to="/login" className="font-bold text-primary-text hover:text-primary">Iniciar sesión</Link></>}>
                <RegisterForm />
              </AuthLayout>
            )
        }
      />

      <Route element={<AppLayout />}>
        <Route path="/catalogo" element={<RutaProtegida><CatalogPage /></RutaProtegida>} />
        <Route path="/libros/:id" element={<RutaProtegida><LibroPage /></RutaProtegida>} />
        <Route path="/libros/:id/ejemplares" element={<RutaProtegida><EjemplaresPage /></RutaProtegida>} />

        <Route path="/mis-prestamos" element={<RutaProtegida rol="estudiante"><MisPrestamosPage /></RutaProtegida>} />
        <Route path="/mis-reservas" element={<RutaProtegida rol="estudiante"><MisReservasPage /></RutaProtegida>} />
        <Route path="/mis-avisos" element={<RutaProtegida rol="estudiante"><MisAvisosPage /></RutaProtegida>} />
        <Route path="/mi-biblioteca" element={<RutaProtegida rol="estudiante"><MiBibliotecaPage /></RutaProtegida>} />

        <Route path="/admin/libros/nuevo" element={<RutaProtegida rol="personal"><BookForm /></RutaProtegida>} />
        <Route path="/admin/libros/:id/editar" element={<RutaProtegida rol="personal"><BookForm /></RutaProtegida>} />
        <Route path="/admin/prestamos" element={<RutaProtegida rol="supervision"><SupervisionPrestamosPage /></RutaProtegida>} />
        <Route path="/admin/estadisticas" element={<RutaProtegida rol="estadisticas"><EstadisticasPage key={user?.id} /></RutaProtegida>} />
        <Route path="/admin/usuarios" element={<RutaProtegida rol="administrador"><AdministracionUsuariosPage /></RutaProtegida>} />
        <Route path="/admin/configuracion-prestamos" element={<RutaProtegida rol="configuracion"><ConfiguracionPrestamosPage /></RutaProtegida>} />

        <Route
          path="*"
          element={
            <PanelMensaje titulo="Página no encontrada">
              <p>La dirección no corresponde a ninguna página de la biblioteca.</p>
              <Link to="/">Volver al inicio</Link>
            </PanelMensaje>
          }
        />
      </Route>
    </Routes>
  );
}

export default App;
