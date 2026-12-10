# Biblioteca Virtual

Aplicación web de biblioteca universitaria. Los estudiantes buscan en un catálogo
de 100.000 libros, piden préstamos, los renuevan y se apuntan a la lista de espera
de los libros sin copias libres. El personal (bibliotecarios y administradores)
gestiona el catálogo, los ejemplares, los usuarios y las reglas de préstamo.

## Arquitectura

\dot
digraph servicios {
  node [shape=box, style="rounded,filled", fillcolor="#eef3fb", fontname="Helvetica", fontsize=11];
  edge [fontname="Helvetica", fontsize=9];
  navegador   [label="Navegador", shape=ellipse, fillcolor="#ffffff"];
  frontend    [label="frontend (React + Nginx)\nlocalhost:5173"];
  gateway     [label="gateway (Spring Cloud Gateway)\nlocalhost:8080"];
  usuarios    [label="usuarios-service\n:8081"];
  catalogo    [label="catalogo-service\n:8082"];
  prestamos   [label="prestamos-service\n:8083"];
  importacion [label="importacion-service\n:8084"];
  postgres    [label="PostgreSQL :5432\n(un esquema por servicio)", shape=cylinder, fillcolor="#fff6e0"];
  { rank=same; usuarios -> prestamos -> catalogo -> importacion [style=invis]; }
  navegador -> frontend;
  frontend -> gateway [label=" /api/**"];
  gateway -> usuarios; gateway -> prestamos; gateway -> catalogo; gateway -> importacion;
  prestamos -> usuarios [style=dashed, color="#888888", label="/internal", constraint=false];
  prestamos -> catalogo [dir=both, style=dashed, color="#888888", label="/internal", constraint=false];
  importacion -> catalogo [style=dashed, color="#888888", label="/internal", constraint=false];
  usuarios -> postgres; prestamos -> postgres; catalogo -> postgres; importacion -> postgres;
}
\enddot

- El navegador solo habla con el frontend (5173): Nginx sirve la web y reenvía
  `/api/**` al gateway (8080).
- El gateway envía cada petición al servicio que toca según el prefijo de la URL.
- Los servicios se llaman entre sí por `/internal/**` (líneas discontinuas),
  directamente en la red de Docker y con la cabecera `X-Internal-Token`.
  El gateway no expone esas rutas.
- Cada servicio tiene su propio esquema en PostgreSQL y sus migraciones Flyway.

Detalle completo: [Arquitectura de microservicios](../ARQUITECTURA-MICROSERVICIOS.md)

## Servicios y paquetes

| Módulo | Puerto | Paquete | Responsabilidad |
|---|---|---|---|
| gateway | 8080 | com.biblioteca.gateway | Punto de entrada único: rutas y estado de los servicios |
| usuarios-service | 8081 | com.biblioteca.usuarios | Registro, login con JWT en cookie y administración de usuarios |
| catalogo-service | 8082 | com.biblioteca.catalogo | Libros, ejemplares, búsqueda y categorías |
| prestamos-service | 8083 | com.biblioteca.prestamos | Préstamos, devoluciones, renovaciones, lista de espera, avisos, estadísticas y reglas de préstamo |
| importacion-service | 8084 | com.biblioteca.importacion | Carga del catálogo de Open Library desde CSV |
| comun-seguridad | - | com.biblioteca.comun | Librería compartida: JWT, cookies, filtros y errores de seguridad |

## Contratos de la API

- [Autenticación](../contrato-autenticacion.md)
- [Registro de estudiantes](../contrato-registro.md)
- [Catálogo](../contrato-catalogo.md)
- [Gestión del catálogo](../contrato-gestion-catalogo.md)
- [Préstamos](../contrato-prestamos.md)

## Cómo leer el código

Todos los servicios siguen las mismas capas:
Controller (recibe la petición HTTP) → Service (reglas de negocio y transacción)
→ Repository (base de datos) → entidad (tabla).

Por dónde empezar: PrestamoService (préstamo, devolución, renovación y
asignación FIFO), SolicitudEsperaService, ConfiguracionPrestamosService,
RutasGateway y JwtService.

## Cómo generar esta documentación

Desde la raíz del repositorio: `doxygen`. El resultado queda en
`build/html/index.html`.
