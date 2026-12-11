# Biblioteca Virtual

Aplicación web para gestionar una biblioteca universitaria simulada. Proyecto de la asignatura
**Proceso de Software y Calidad** (Universidad de Deusto, curso 2026-27), desarrollado por el equipo
DSPQ26-27 con Scrum en tres sprints de dos semanas.

- **Documentación e informes (GitHub Pages):** https://dspq26-27.github.io/virtual-library/
- **Integración continua (GitHub Actions):** https://github.com/DSPQ26-27/virtual-library/actions
- **Tablero Scrum (GitHub Projects):** https://github.com/orgs/DSPQ26-27/projects/2

## Índice

1. [Finalidad](#1-finalidad)
2. [Arquitectura](#2-arquitectura)
3. [Tecnologías](#3-tecnologías)
4. [Requisitos previos](#4-requisitos-previos)
5. [Arrancar con Docker](#5-arrancar-con-docker)
6. [Acceso: web, API y usuarios de prueba](#6-acceso-web-api-y-usuarios-de-prueba)
7. [Pruebas](#7-pruebas)
8. [Informes de cobertura y rendimiento](#8-informes-de-cobertura-y-rendimiento)
9. [Documentación (Doxygen)](#9-documentación-doxygen)
10. [Estructura del repositorio](#10-estructura-del-repositorio)
11. [Metodología de trabajo](#11-metodología-de-trabajo)
12. [Problemas frecuentes](#12-problemas-frecuentes)

## 1. Finalidad

No hay una biblioteca física detrás: ejemplares, préstamos y devoluciones se gestionan de forma
digital. El catálogo tiene 100.000 libros reales de Open Library.

| Rol | Qué puede hacer |
|---|---|
| **Estudiante** | Registrarse, buscar en el catálogo, pedir, renovar y devolver préstamos, apuntarse a la lista de espera de un libro sin copias libres y consultar sus avisos |
| **Bibliotecario** | Crear, editar y retirar libros y ejemplares, supervisar todos los préstamos y ver estadísticas |
| **Administrador** | Todo lo del bibliotecario, además de activar o desactivar cuentas, cambiar roles y configurar las reglas de préstamo |

Reglas de préstamo (los valores por defecto los puede cambiar el administrador):

- Un préstamo dura **30 días** y se puede renovar **2 veces**.
- Un estudiante puede tener como máximo **5 préstamos activos**.
- Con algún préstamo vencido no se pueden pedir préstamos nuevos ni renovar.
- No se puede renovar si hay estudiantes esperando ese libro y no quedan copias libres.
- Si no hay copias libres, el estudiante se apunta a una lista de espera **FIFO**: al devolverse
  una copia, se asigna automáticamente al primer estudiante de la cola que pueda recibirla.

## 2. Arquitectura

```
Navegador ──► frontend (React + Nginx, :5173) ──/api/**──► gateway (Spring Cloud Gateway, :8080)
                                                                 │
              ┌──────────────────────┬──────────────────────┬───┴──────────────────┐
              ▼                      ▼                      ▼                      ▼
     usuarios-service       prestamos-service      catalogo-service      importacion-service
          :8081                  :8083                  :8082                  :8084
              └──────────────────────┴──────────┬───────────┴──────────────────────┘
                                                ▼
                                PostgreSQL 17 (un esquema por servicio)
```

- El navegador solo habla con el **frontend**. Nginx sirve la web y reenvía `/api/**` al **gateway**,
  que envía cada petición al servicio que corresponde según el prefijo de la URL.
- Cada servicio tiene **su propio esquema** de PostgreSQL y sus migraciones **Flyway**.
- Los servicios se llaman entre sí por `/internal/**`, directamente en la red de Docker y con la
  cabecera `X-Internal-Token`. El gateway no expone esas rutas.
- La sesión es un **JWT en una cookie HttpOnly** (`BIBLIOTECA_TOKEN`) que cada servicio valida por su
  cuenta; las escrituras están protegidas contra CSRF.
- **Préstamos es la fuente de verdad** de la disponibilidad de los ejemplares. Catálogo mantiene una
  réplica para mostrarla, actualizada mediante el patrón *outbox*.
- Solo se publican en el equipo los puertos **5173** (web) y **8080** (API), y solo en `127.0.0.1`.

Detalle completo: [docs/ARQUITECTURA-MICROSERVICIOS.md](docs/ARQUITECTURA-MICROSERVICIOS.md).

## 3. Tecnologías

| Parte | Tecnologías |
|---|---|
| Backend | Java 21, Spring Boot 4, Spring Security, Spring Data JPA, Spring Cloud Gateway, Flyway |
| Base de datos | PostgreSQL 17 (H2 en las pruebas) |
| Frontend | React 19, Vite, React Router, Tailwind CSS |
| Construcción | Maven multimódulo con Maven Wrapper (`mvnw`) |
| Despliegue | Docker y Docker Compose, Nginx |
| Pruebas | JUnit, Mockito, MockMvc, Testcontainers, node:test, Vitest, Testing Library, Playwright, Gatling |
| Calidad y documentación | JaCoCo (mínimo 80 % por módulo), Surefire, Doxygen, GitHub Actions, GitHub Pages |

## 4. Requisitos previos

Para **arrancar la aplicación** solo hace falta:

- **Docker Desktop** en marcha (incluye Docker Compose v2).
- **Git**.
- Los puertos **5173** y **8080** libres.

Para **ejecutar las pruebas o desarrollar** sin Docker, además:

- **Java 21** (JDK). Maven no hace falta instalarlo: el repositorio incluye el Maven Wrapper.
- **Node.js 24** y npm.
- **Doxygen** y **Graphviz**, solo para generar la documentación
  (en Windows: `winget install DimitriVanHeesch.Doxygen` y `winget install Graphviz.Graphviz`).

## 5. Arrancar con Docker

Todos los comandos se ejecutan desde la **carpeta raíz** del repositorio.

**1. Clonar y preparar la configuración**

```bash
git clone https://github.com/DSPQ26-27/virtual-library.git
cd virtual-library
cp .env.example .env
```

En Windows (PowerShell o CMD) el último comando es `copy .env.example .env`. El `.env` guarda las
contraseñas y secretos y **nunca se sube al repositorio**. Los valores de `.env.example` sirven tal
cual para probar en local.

**2. (Opcional) Cargar los 100.000 libros**

Por defecto solo se cargan 4 libros de ejemplo. Para importar el catálogo completo
(`catalogo/catalogo_100k.zip`), cambiar en el `.env`:

```
IMPORTACION_AUTO=true
```

El servicio de importación lo carga una sola vez al arrancar, en unos minutos.

**3. Construir y arrancar**

```bash
docker compose -f compose.microservicios.yml up -d --build --wait
```

La primera vez tarda varios minutos porque compila el backend y el frontend. `--wait` no termina
hasta que todos los contenedores están sanos.

**4. Comprobar**

```bash
docker compose -f compose.microservicios.yml ps
curl http://localhost:8080/api/health
```

Todos los contenedores deben aparecer `(healthy)`, salvo `esquemas`, que prepara la base de datos y
termina (`Exited (0)`). La respuesta de `/api/health` debe indicar `"estado":"UP"`. En Windows,
usar `curl.exe` en lugar de `curl`.

**Parar y limpiar**

```bash
docker compose -f compose.microservicios.yml stop      # para; se reanuda con "start"
docker compose -f compose.microservicios.yml down      # borra los contenedores y conserva los datos
docker compose -f compose.microservicios.yml down -v   # borra también la base de datos
```

Más detalle: [docs/DESPLIEGUE-DOCKER.md](docs/DESPLIEGUE-DOCKER.md).

## 6. Acceso: web, API y usuarios de prueba

| Qué | Dirección |
|---|---|
| Aplicación web | http://localhost:5173 |
| Estado de los servicios | http://localhost:8080/api/health |
| API REST (a través del gateway) | http://localhost:8080/api/... |
| Swagger UI del servicio de préstamos | http://localhost:8080/swagger-ui.html |

Usuarios de prueba (solo en local, perfil `dev`):

| Correo | Contraseña | Rol |
|---|---|---|
| `admin@biblioteca.local` | `Admin123!` | Administrador |
| `bibliotecario@biblioteca.local` | `Biblio123!` | Bibliotecario |
| `estudiante1@biblioteca.local` (también `estudiante2` y `estudiante3`) | `Estudiante123!` | Estudiante |

También se puede crear una cuenta de estudiante desde la pantalla **Crear cuenta**.

Los contratos de la API están en `docs/`: [autenticación](docs/contrato-autenticacion.md),
[registro](docs/contrato-registro.md), [catálogo](docs/contrato-catalogo.md),
[gestión del catálogo](docs/contrato-gestion-catalogo.md) y [préstamos](docs/contrato-prestamos.md).

## 7. Pruebas

Todas se ejecutan también en GitHub Actions en cada *push* y en cada *pull request*
([.github/workflows/ci.yml](.github/workflows/ci.yml)). No se fusiona nada sin todos los checks en verde.

**Backend** (desde `backend/`; en Windows, `.\mvnw` en lugar de `./mvnw`):

```bash
cd backend
./mvnw verify                                                  # todos los módulos, con cobertura
./mvnw -pl prestamos-service -am '-Dtest=*UnitTests,*IntegrationTests' verify   # un solo servicio
```

- **Unitarias** (`*UnitTests`): reglas de negocio con Mockito, sin base de datos.
- **De integración** (`*IntegrationTests`): Spring completo con H2 y MockMvc.
- **Con PostgreSQL real** (`*Postgres*IT`): necesitan Docker, porque usan Testcontainers.

```bash
./mvnw -pl usuarios-service,catalogo-service,prestamos-service,importacion-service -am '-Dtest=*Postgres*IT' '-Dsurefire.failIfNoSpecifiedTests=false' -Djacoco.skip=true test
```

**Frontend** (desde `frontend/`):

```bash
cd frontend
npm ci
npm run test:unit          # servicios y utilidades (node:test)
npm run test:components    # componentes React (Vitest + Testing Library)
npm run test:browser       # escenarios en un navegador real con la API simulada (Playwright)
npm run test:e2e           # de extremo a extremo con el backend real (Playwright, necesita Docker)
```

## 8. Informes de cobertura y rendimiento

**Cobertura (JaCoCo).** `./mvnw verify` comprueba que cada módulo tiene al menos un 80 % de líneas
cubiertas; si no, el build falla. Después de ejecutarlo, los informes HTML están en:

- `backend/jacoco-report/target/site/jacoco-aggregate/index.html`: todos los módulos juntos.
- `backend/<módulo>/target/site/jacoco/index.html`: un módulo.

**Resultados de las pruebas (Surefire).** Para generar la página HTML con todos los tests:

```bash
cd backend
./mvnw surefire-report:report-only -Daggregate=true -DlinkXRef=false
```

**Rendimiento (Gatling).** Las pruebas están en `performance/` y se lanzan en Windows con PowerShell,
desde esa carpeta (necesitan Docker):

```powershell
cd performance
powershell -NoProfile -ExecutionPolicy Bypass -File .\bateria.ps1 -Prueba Smoke
powershell -NoProfile -ExecutionPolicy Bypass -File .\bateria.ps1 -Prueba Carga
powershell -NoProfile -ExecutionPolicy Bypass -File .\bateria.ps1 -Prueba Estres
```

Los informes ya generados están en `docs/performance/` y sus conclusiones en
[docs/performance/LEEME.md](docs/performance/LEEME.md). Explicación completa:
[performance/README.md](performance/README.md).

**Todos los informes publicados:** https://dspq26-27.github.io/virtual-library/ (documentación,
pruebas, cobertura y rendimiento). Los publica el workflow
[.github/workflows/pages.yml](.github/workflows/pages.yml) en cada *merge* a `main`.

## 9. Documentación (Doxygen)

La documentación del código se genera con **Doxygen** a partir de los comentarios Javadoc del backend.
Incluye la arquitectura con el diagrama de servicios, los contratos de la API y todas las clases,
con diagramas y el código fuente navegable. La configuración está en el [Doxyfile](Doxyfile).

Desde la raíz del repositorio:

```bash
doxygen
```

El resultado queda en `build/html/index.html` (la carpeta `build/` no se sube al repositorio).
También está publicada en GitHub Pages: https://dspq26-27.github.io/virtual-library/doxygen/

## 10. Estructura del repositorio

```
virtual-library/
├── backend/                     Maven multimódulo (Java 21, Spring Boot 4)
│   ├── comun-seguridad/         librería común: JWT, cookies y filtros de seguridad
│   ├── gateway/                 punto de entrada de la API (:8080)
│   ├── usuarios-service/        registro, login y administración de usuarios (:8081)
│   ├── catalogo-service/        libros, ejemplares y búsqueda (:8082)
│   ├── prestamos-service/       préstamos, lista de espera, avisos, estadísticas y reglas (:8083)
│   ├── importacion-service/     importación del catálogo desde CSV (:8084)
│   └── jacoco-report/           informe de cobertura conjunto
├── frontend/                    React + Vite, servido por Nginx
├── performance/                 pruebas de rendimiento con Gatling
├── docs/                        arquitectura, contratos de la API, validaciones e informes
├── catalogo/catalogo_100k.zip   catálogo de 100.000 libros de Open Library
├── docker/postgres/init/        creación de esquemas y roles de PostgreSQL
├── scripts/                     preparación de datos y migración desde el monolito
├── compose.microservicios.yml   arranque completo con Docker Compose
├── Doxyfile                     configuración de Doxygen
└── .env.example                 plantilla de la configuración local
```

## 11. Metodología de trabajo

Scrum adaptado a un equipo de cuatro, con el tablero en GitHub Projects (backlog, una vista por
sprint, estado, Story Points, iteración y prioridad).

| Sprint | Fechas | Objetivo |
|---|---|---|
| Sprint 1 | 21 oct – 3 nov 2026 | Base del sistema: registro, login con roles y catálogo (US01–US03) |
| Sprint 2 | 4 – 17 nov 2026 | Circulación: búsqueda, gestión del catálogo, préstamo, devolución, renovación, lista de espera y bloqueo (US04–US12) |
| Sprint 3 | 18 nov – 11 dic 2026 | MVP completo y calidad: microservicios, Docker, CI, supervisión, avisos, estadísticas, usuarios y reglas (US13–US18), rendimiento y documentación |

Cada tarea sigue el mismo flujo: issue del Sprint Backlog → rama desde `main` → *pull request* que
enlaza la issue con `Closes #n` → CI en verde y revisión → *merge* y la issue pasa a `Done`.

**Definition of Done:** la tarea está implementada y funciona, cumple sus criterios de aceptación,
supera sus pruebas, se ha revisado, está integrada en `main` y la documentación está actualizada.

## 12. Problemas frecuentes

| Problema | Solución |
|---|---|
| `port is already allocated` al arrancar | Otro programa usa el 5173 o el 8080 (por ejemplo, `npm run dev`). Cerrarlo o cambiar `FRONTEND_PUERTO` / `GATEWAY_PUERTO` en el `.env` |
| Solo aparecen 4 libros | Poner `IMPORTACION_AUTO=true` en el `.env` y ejecutar `docker compose -f compose.microservicios.yml up -d importacion` |
| Un contenedor no llega a `healthy` | Ver su registro: `docker compose -f compose.microservicios.yml logs <servicio>` |
| `./mvnw: not found` o no se reconoce `mvnw` | Ejecutarlo desde `backend/`; en Windows, `.\mvnw` |
| Un libro sale disponible un instante después de prestarlo | Es normal: Catálogo recibe el cambio de Préstamos en unos segundos (outbox). Recargar |
| La sesión se cierra sola | El JWT caduca a los 30 minutos. Volver a iniciar sesión |
