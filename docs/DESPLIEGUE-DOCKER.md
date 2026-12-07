# Despliegue con Docker Compose

Guía para levantar la Biblioteca Virtual completa con un solo comando (#110). El fichero
`compose.microservicios.yml` arranca estos contenedores, todos en la red interna `biblioteca-net`:

| Contenedor | Qué es | Puerto en tu ordenador |
|---|---|---|
| `postgres` | PostgreSQL 17, base `biblioteca` con un esquema y un rol por servicio | ninguno |
| `esquemas` | Tarea de un solo uso: crea o corrige esquemas y roles y termina (`Exited (0)`) | ninguno |
| `usuarios`, `catalogo`, `prestamos`, `importacion` | Los cuatro microservicios | ninguno |
| `gateway` | Puerta de entrada de la API | `127.0.0.1:8080` |
| `frontend` | La web (React compilada y servida por Nginx, que reenvía `/api` al gateway) | `127.0.0.1:5173` |

Solo el frontend y el gateway publican puerto, y solo para este ordenador. El resto se comunica por
la red interna usando el nombre del contenedor (`http://usuarios:8081`, `postgres:5432`...).

## Requisitos

- Docker Desktop en marcha (incluye Docker Compose v2).
- Git.
- Los puertos 5173 y 8080 libres (por ejemplo, sin `npm run dev` lanzado a la vez).

Todos los comandos se ejecutan **desde la carpeta raíz del proyecto**, donde está `compose.microservicios.yml`.

## 1. Preparar

```bash
git clone https://github.com/DSPQ26-27/virtual-library.git
cd virtual-library
copy .env.example .env        # en Linux o macOS: cp .env.example .env
```

El `.env` guarda las contraseñas y secretos y **nunca se sube al repositorio**. Los valores de
ejemplo de `.env.example` sirven tal cual para probar en local. Fuera de una prueba local hay que
cambiarlos, sobre todo `JWT_SECRET` e `INTERNAL_TOKEN` (`.env.example` explica cómo generar uno aleatorio).

## 2. Arrancar

```bash
docker compose -f compose.microservicios.yml up -d --build
```

- `--build` construye las imágenes. La primera vez tarda unos minutos porque compila el backend con
  Maven y el frontend con Vite; después Docker reutiliza su caché y tarda segundos.
- `-d` deja los contenedores funcionando en segundo plano.
- Orden de arranque (`depends_on` con healthchecks): `postgres` sano → `esquemas` termina →
  `usuarios` y `catalogo` → `prestamos` e `importacion` → `gateway` → `frontend`.
- Al arrancar, cada servicio aplica sus migraciones Flyway en su esquema; no hay que crear tablas a mano.

## 3. Comprobar

```bash
docker compose -f compose.microservicios.yml ps
```

Los 7 contenedores deben aparecer `(healthy)` (tarda alrededor de un minuto). En la columna PORTS
solo el frontend y el gateway muestran `127.0.0.1:...->...`.

- Web: <http://localhost:5173>
- Estado de los servicios: <http://localhost:8080/api/health> (todos `UP`)

Usuarios de ejemplo (perfil `dev`, cargados por Flyway):

| Correo | Contraseña | Rol |
|---|---|---|
| `admin@biblioteca.local` | `Admin123!` | Administrador |
| `bibliotecario@biblioteca.local` | `Biblio123!` | Bibliotecario |
| `estudiante1@biblioteca.local` (también 2 y 3) | `Estudiante123!` | Estudiante |

## 4. Parar

```bash
docker compose -f compose.microservicios.yml stop    # para los contenedores; se reanudan con "start"
docker compose -f compose.microservicios.yml down    # borra los contenedores, pero CONSERVA los datos
```

Los datos de PostgreSQL están en el volumen `biblioteca_ms_pgdata`, que sobrevive a `stop` y a `down`.

## 5. Reconstruir después de cambiar código

```bash
docker compose -f compose.microservicios.yml up -d --build              # todo lo que haya cambiado
docker compose -f compose.microservicios.yml up -d --build prestamos    # solo un servicio
```

## 6. Limpiar y empezar de cero

```bash
docker compose -f compose.microservicios.yml down -v
```

⚠️ `-v` borra también el volumen, es decir, **todos los datos de la base**. En el siguiente `up`
Flyway vuelve a crear las tablas y los datos de ejemplo.

## 7. Catálogo de 100.000 libros

Por defecto solo se cargan 4 libros de ejemplo. Para importar el catálogo completo
(`catalogo/catalogo_100k.zip`), poner `IMPORTACION_AUTO=true` en el `.env` y volver a ejecutar
`up -d`: el servicio de importación lo carga una sola vez si el catálogo tiene menos libros de los
esperados. También lo puede lanzar un bibliotecario con `POST /api/importaciones`.

## 8. Consultar la base de datos

PostgreSQL no publica puerto. Para consultarla se entra en el contenedor:

```bash
docker exec -it biblioteca-ms-postgres psql -U biblioteca_admin -d biblioteca
```

Para conectar una herramienta externa (DBeaver, pgAdmin) o arrancar un servicio con `mvn` fuera de
Docker, se puede descomentar el bloque `ports` del servicio `postgres` en `compose.microservicios.yml`.

## 9. Problemas frecuentes

| Síntoma | Causa y solución |
|---|---|
| `compose file ... The system cannot find the file specified` | No estás en la carpeta raíz del proyecto: `cd` a la carpeta que contiene `compose.microservicios.yml`. |
| `Define JWT_SECRET` (u otra variable) | Falta el `.env` o una variable: copia `.env.example` a `.env`. |
| `port is already allocated` en 5173 u 8080 | Otro programa usa el puerto (por ejemplo `npm run dev`). Páralo o cambia `FRONTEND_PUERTO` / `GATEWAY_PUERTO` en el `.env`. |
| `esquemas` falla tras cambiar `POSTGRES_ADMIN_PASSWORD` | La contraseña del administrador solo se fija al crear el volumen. Vuelve a la anterior o empieza de cero con `down -v` (borra los datos). Las contraseñas de los roles de servicio sí se actualizan solas. |
| Un servicio no llega a `healthy` | Mira su registro: `docker compose -f compose.microservicios.yml logs prestamos`. |

## 10. Evidencia: arranque desde cero (#113, 07/12/2026)

Procedimiento, simulando a alguien que descarga el proyecto por primera vez:

1. `docker compose -f compose.microservicios.yml down -v` para borrar contenedores y datos.
2. `git clone` del repositorio en una carpeta nueva y `copy .env.example .env`, **sin editar ningún valor**.
3. `docker compose -f compose.microservicios.yml up -d --build`.

Resultados:

- Los 7 contenedores quedaron `(healthy)` en torno a un minuto: PostgreSQL a los 7 s, Usuarios y
  Catálogo a los 37 s, Préstamos e Importación a los 57 s, y después el gateway y el frontend.
  Las imágenes se reutilizaron de la caché de Docker (13 s de construcción); una compilación sin
  caché tarda unos 2,5 minutos.
- Solo el frontend (`127.0.0.1:5173`) y el gateway (`127.0.0.1:8080`) publicaban puerto.
- Flyway creó todas las tablas sin intervención manual. Tablas por esquema (cada una incluye su
  `flyway_schema_history`):

  | Esquema | Tablas |
  |---|---|
  | catalogo | 5 |
  | importacion | 2 |
  | prestamos | 6 |
  | usuarios | 2 |

- Migraciones aplicadas, todas con `success = t`:

  | Servicio | Migraciones |
  |---|---|
  | usuarios | V1 crear usuarios · R usuarios desarrollo |
  | catalogo | V1 crear catalogo · V2 índices de búsqueda · R catálogo desarrollo |
  | prestamos | V1 crear préstamos · V2 un préstamo activo por ejemplar · R circulación desarrollo |
  | importacion | V1 crear importaciones |

- La web en <http://localhost:5173> mostró el catálogo de ejemplo y permitió iniciar sesión como estudiante.
- Persistencia: tras `down` y `up` (sin `-v`) los préstamos hechos seguían guardados (comprobado en #112).

Consultas usadas para comprobar Flyway:

```bash
docker exec biblioteca-ms-postgres psql -U biblioteca_admin -d biblioteca -c "SELECT table_schema AS esquema, count(*) AS tablas FROM information_schema.tables WHERE table_schema IN ('usuarios','catalogo','prestamos','importacion') GROUP BY table_schema ORDER BY 1;"
docker exec biblioteca-ms-postgres psql -U biblioteca_admin -d biblioteca -c "SELECT 'usuarios' AS servicio, version, description, success FROM usuarios.flyway_schema_history UNION ALL SELECT 'catalogo', version, description, success FROM catalogo.flyway_schema_history UNION ALL SELECT 'prestamos', version, description, success FROM prestamos.flyway_schema_history UNION ALL SELECT 'importacion', version, description, success FROM importacion.flyway_schema_history;"
```
