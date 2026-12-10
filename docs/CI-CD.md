# CI/CD de Biblioteca Virtual

La **integración continua (CI)** ejecuta automáticamente las comprobaciones del
proyecto cuando cambia el código. La **entrega continua (CD)** de esta primera
fase prepara archivos descargables una vez superadas las comprobaciones; todavía
no despliega la aplicación en ningún servidor.

## Cuándo se ejecuta

El workflow `.github/workflows/ci.yml` se inicia al hacer push a `main`, al
abrir o actualizar una pull request hacia `main`, o manualmente desde la pestaña
**Actions** mediante **Run workflow**. Usa runners Ubuntu, Java 21 y Node 24.

```mermaid
flowchart LR
    A[Push, pull request o ejecución manual] --> B[Backend: JUnit, H2, JaCoCo]
    A --> C[PostgreSQL: Testcontainers]
    A --> D[Frontend: JavaScript, React, build]
    A --> E[Playwright: mocks y E2E real]
    B --> F{Todas correctas y rama main}
    C --> F
    D --> F
    E --> F
    F --> G[Publicar JAR y frontend compilado]
```

## Comprobaciones

- **Backend** compila y ejecuta las pruebas habituales de JUnit y Mockito y las
  pruebas de integración H2 con `mvn '-Dtest=*UnitTests,*IntegrationTests' verify`. JaCoCo comprueba la cobertura.
  El filtro mantiene PostgreSQL en su job propio; `mvn test` sin filtro sí incluye `*IT`.
- **PostgreSQL** comprueba Docker y ejecuta las clases `*Postgres*IT` mediante
  Testcontainers y PostgreSQL 17. Es una base temporal propia; no usa la base
  de desarrollo. JaCoCo se omite en este job para mantener separado el informe H2.
- **Frontend** ejecuta `npm ci`, las pruebas JavaScript con Node, los tests de
  componentes React y la compilación de Vite.
- **Playwright** ejecuta primero las pruebas de navegador con API simulada y
  después las E2E reales. Estas últimas levantan frontend, backend y un contenedor
  PostgreSQL temporal; usan Chromium, sesiones y API reales. No demuestran por sí
  solas concurrencia ni rendimiento.
- **Entrega** depende de los cuatro jobs anteriores y solo se ejecuta para
  `main` en un push o una ejecución manual. Genera el JAR ejecutable y `dist`.

Si un comando de pruebas falla, falla su job y la entrega no se ejecuta. Los
jobs independientes pueden ejecutarse en paralelo. La publicación de informes
se intenta también ante fallos; si la herramienta no llegó a crear archivos,
puede no haber informe para descargar.

## Descargas de Maven Central

En la [ejecución #52](https://github.com/DSPQ26-27/virtual-library/actions/runs/48312030593/job/148331434366),
el job de Catálogo se detuvo al descargar `maven-jar-plugin:3.4.2`: Maven Central
respondió HTTP 429 (`Too Many Requests`). Falló la resolución de un plugin en
`comun-seguridad`, antes de ejecutar Catálogo, por lo que tampoco se generaron
sus informes de pruebas ni cobertura.

La matriz de backend ejecuta como máximo dos módulos a la vez. Su `MAVEN_OPTS`
limita a dos los hilos del conector y del recolector de POM, y configura hasta
cinco reintentos HTTP ante 429, 502, 503 o 504. La espera comienza en diez segundos,
crece hasta un máximo de sesenta y respeta `Retry-After` dentro de ese límite.
Son opciones del [Maven Artifact Resolver](https://maven.apache.org/resolver/configuration.html).
Las pruebas y los controles JaCoCo siguen ejecutándose con `verify`; un fallo
funcional o de cobertura hace fallar el job.

Comprobación local del 9 de diciembre de 2026: con esta configuración, la misma orden de CI
`mvn --batch-mode --no-transfer-progress -pl catalogo-service -am verify` pasa con
115 pruebas de Catálogo y 27 de seguridad común. Cobertura de líneas en Catálogo:
97,79 %. Un repositorio HTTP local confirma la recuperación después de dos 429,
el fallo tras seis peticiones ante un 429 persistente y el fallo inmediato ante
un 403. La ejecución remota de la corrección se comprobará al subir la rama.

## Consultar resultados y artefactos

En GitHub, abrir **Actions**, seleccionar **CI - Biblioteca Virtual** y entrar
en la ejecución deseada. Cada job muestra sus pasos y registros. En
**Artifacts**, cuando se hayan generado, se pueden descargar:

- `backend-informes-<módulo>`: informe JaCoCo HTML/XML/CSV y resultados de Surefire.
- `postgres-informes`: resultados de las pruebas PostgreSQL.
- `playwright-informes`: informe HTML E2E y capturas o trazas de fallos.
- `backend-jar` y `frontend-dist`: archivos de entrega, únicamente en `main`
  después de superar los controles obligatorios.

Los archivos se generan en cada ejecución de GitHub: los resultados locales
anteriores no demuestran que el workflow haya funcionado en el runner remoto.
El mínimo de cobertura de líneas es del 80 % por módulo. Las reglas de protección
de rama se configuran aparte en GitHub.

## Rendimiento y siguiente paso de despliegue

Gatling se mantiene manual porque requiere un entorno aislado, datos preparados
y una decisión explícita sobre la carga; no se ejecuta en cada push. Sus
comandos están en `performance/README.md`.

Para automatizar un despliegue real faltan, entre otros, definir un entorno de
producción y su infraestructura, gestionar secretos, configurar el destino y
los permisos mínimos, y decidir cómo verificar y revertir una entrega. Este
workflow no publica releases ni modifica servidores.
