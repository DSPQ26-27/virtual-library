# Pruebas por servicio — subtarea #115 (principal #114)

## Organización y nombres

La migración al backend de microservicios ya estaba realizada al comenzar esta tarea. No se ha creado otra copia de las pruebas: cada servicio conserva sus pruebas en `backend/<modulo>/src/test/java`, con el mismo paquete que su código. Seguridad compartida tiene sus pruebas en `comun-seguridad` y el enrutado en `gateway`.

- `ClaseUnitTests`: prueba una clase sin arrancar Spring, HTTP ni una base. Mockito representa sus dependencias.
- `ClaseIntegrationTests`: prueba colaboración real con Spring, H2, seguridad o un servidor HTTP local.
- `*Postgres*IT`: integración con PostgreSQL 17 temporal mediante Testcontainers. Requiere Docker; un Docker inaccesible hace fallar la ejecución, no se oculta con un skip.
- Configuraciones y utilidades de apoyo no son suites y no reciben estos sufijos.

Se separaron las agrupaciones de unitarias: CookieJwt, RespuestasErrorSeguridad, TokensRevocadosEnMemoria, UsuarioToken, los dos filtros, RegistrationService, LibraryUserDetailsService, LibroGestionService, EjemplarGestionService, LibroService y Ejemplar tienen ficheros propios. Renovación pertenece a PrestamoService: sus casos están en el grupo `@Nested Renovacion` de `PrestamoServiceUnitTests`, con su preparación y mocks. Las integraciones de recorridos completos mantienen agrupación por escenario; no se presentan como unitarias. Los nombres de métodos describen la situación y el resultado esperado en español y se conservan para facilitar la comparación.

Esto organiza las pruebas existentes por clase bajo prueba; no significa que todas las clases, DTO o excepciones del backend tengan ya una unitaria dedicada ni que una cobertura alta demuestre ausencia de errores.

## Ejecutar

Desde `backend`, con Java 21 y Docker Desktop arrancado:

```powershell
.\mvnw.cmd test
.\mvnw.cmd clean verify
```

Surefire incluye explícitamente UnitTests, IntegrationTests e IT; por tanto `mvn test` ya no deja fuera PostgreSQL. `verify` añade el control de cobertura mínima del 80 % de líneas por módulo.

Para un servicio con sus dependencias, sin instalar artefactos previamente:

```powershell
.\mvnw.cmd -pl prestamos-service -am test
```

Cambiar `prestamos-service` por usuarios-service, catalogo-service, importacion-service o gateway. Para ejecutar literalmente `mvn test` dentro de un módulo desde una copia nueva, instalar primero su dependencia compartida desde `backend`:

```powershell
.\mvnw.cmd -pl comun-seguridad -am install -DskipTests '-Djacoco.skip=true'
cd prestamos-service
..\mvnw.cmd test
```

Se necesita Maven instalado para usar `mvn` en vez del wrapper. Esa instalación inicial compila e instala el POM padre y seguridad compartida; no sustituye la ejecución posterior de las pruebas.

Filtros opcionales desde `backend`:

```powershell
.\mvnw.cmd '-Dtest=*UnitTests' test
.\mvnw.cmd '-Dtest=*IntegrationTests' test
.\mvnw.cmd '-Dtest=*Postgres*IT' test
```

CI mantiene dos ejecuciones: backend (unitarias e integración H2/HTTP) con filtro explícito, y PostgreSQL con Testcontainers. Pages usa el primer filtro para generar sus informes sin necesitar Docker. No se rebaja la cobertura ni se eliminan aserciones.

## Conservación y evidencias

El enunciado cita 230 pruebas y 20 de Testcontainers de una versión anterior. La revisión actual parte de **515 métodos** anotados con Test/ParameterizedTest en seis módulos, incluidos **34 métodos PostgreSQL**. No se fuerza la cifra histórica eliminando casos. Los métodos parametrizados producen varios casos JUnit y los informes Surefire muestran ese total expandido.

[inventario-pruebas-115.csv](inventario-pruebas-115.csv) relaciona cada método anterior con su fichero actual. La comparación automática conserva todos los nombres y multiplicidades; no se elimina ningún método de prueba. Los cuerpos de pruebas y sus aserciones se mantienen, salvo referencias al nombre de clases renombradas.

JaCoCo genera `backend/<modulo>/target/site/jacoco/index.html` y `jacoco.xml` en la fase test; Surefire deja los resultados en `target/surefire-reports`. El agregado está en `backend/jacoco-report/target/site/jacoco-aggregate/index.html` después de verify. Los resultados se regeneran, no se copian de informes anteriores.

## Resultado de la verificación

Ejecución local del 10/12/2026: `./mvnw.cmd --batch-mode --no-transfer-progress clean verify`, Java Temurin 21.0.12.1, Maven Wrapper del proyecto, Docker Desktop 29.9.2 y PostgreSQL 17.11 de Testcontainers. **BUILD SUCCESS**, incluidos todos los módulos y el agregado. La cobertura de esta tabla combina unitarias, integración H2/HTTP y PostgreSQL; no se confunde con el informe filtrado de CI.

| Módulo | Casos JUnit | PostgreSQL incluidos | Fallos / omitidos | Líneas cubiertas / totales | Cobertura de líneas |
| --- | ---: | ---: | --- | ---: | ---: |
| comun-seguridad | 27 | 0 | 0 / 0 | 194 / 200 | 97,0 % |
| gateway | 21 | 0 | 0 / 0 | 82 / 93 | 88,17 % |
| usuarios-service | 64 | 2 | 0 / 0 | 244 / 249 | 97,99 % |
| catalogo-service | 118 | 3 | 0 / 0 | 486 / 497 | 97,79 % |
| prestamos-service | 283 | 28 | 0 / 0 | 757 / 768 | 98,57 % |
| importacion-service | 33 | 1 | 0 / 0 | 360 / 381 | 94,49 % |

Total: **546 casos JUnit**, sin fallos, errores ni omisiones. Los 515 métodos de origen conservan exactamente sus cuerpos (comparación ignorando espacios), no solo su cantidad. El límite mínimo de cobertura del 80 % pasa en los seis módulos con código.

También se ejecutó `test` de forma independiente desde la carpeta de cada uno de los seis módulos, tras instalar el padre y comun-seguridad: **las seis ejecuciones terminaron en BUILD SUCCESS**. Los logs locales quedan en `output/tests-114*.log` (no se versionan). Los HTML completos se regeneran en target y los publica CI como artefactos.

El refuerzo posterior de reglas y la nueva medición se documentan en [cobertura #116](cobertura-116.md).

Las comprobaciones de concurrencia, seguridad y reinicio real están en [refuerzo #117](concurrencia-seguridad-recuperacion-117.md).
