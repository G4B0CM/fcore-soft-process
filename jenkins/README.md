# FCORE CI con Jenkins (Docker)

Pipeline **Multibranch** que sigue la estrategia **GitFlow** del repositorio, con análisis de calidad, ejecución paralela, cache, ejecución selectiva y una **Shared Library** reutilizable.

## Estrategia de branching

```
feature/*  bug-fix/*  refactor/*  ──PR──▶  dev  ──PR──▶  main
```

| Rama | Etapas |
|------|--------|
| `feature/*`, `bug-fix/*`, `refactor/*` | Dependencias + lint + tests **solo del módulo que cambió** |
| PR hacia `dev` o `main` | Lo anterior + `next build` + quality gate de issues nuevos |
| `dev` | Todo + SonarQube |
| `main` | Todo + SonarQube + imágenes Docker (`fcore-backend`, `fcore-frontend`) |

Un cambio en `Jenkinsfile` o en `jenkins/` valida ambos módulos. El parámetro `FORZAR_COMPLETO` valida todo en cualquier rama.

## Etapas del pipeline (`/Jenkinsfile`)

| Etapa | Herramientas | Qué rompe el build |
|-------|--------------|--------------------|
| Preparación | git diff contra la rama destino | — |
| Dependencias (paralelo) | venv de Python ‖ `node_modules` (con cache) | Error de instalación |
| Calidad y tests (paralelo ×4) | flake8 ‖ pytest + cobertura ‖ ESLint ‖ TypeScript | flake8 grave (E9, F63, F7, F82), test fallido, cobertura < 70 %, error de tipos |
| Build frontend | `next build` (con cache `.next/cache`) | Error de compilación |
| SonarQube | sonar-scanner + quality gate | Quality gate distinto de OK → UNSTABLE |
| Empaquetado Docker (paralelo) | `docker build` backend ‖ frontend | Error de build |

**Quality gate de issues nuevos (warnings-ng):** el código heredado tiene 558 avisos de flake8 y 199 de ESLint. No rompen el build, pero si una rama **agrega** issues respecto de su rama destino, el build queda **UNSTABLE** y GitHub muestra ✖ en el módulo.

## Notificaciones (`post`)

| Bloque | Acción |
|--------|--------|
| `always` | Estados finales en GitHub: `fcore/pipeline`, `fcore/backend`, `fcore/frontend` y `fcore/sonarqube` |
| `success` / `unstable` / `failure` / `aborted` | Correo HTML. Los éxitos solo se notifican en `dev`, `main` y PRs |
| `cleanup` | Borra los reportes; el checkout y las dependencias se reutilizan |

Al empezar, el pipeline publica `pending` en GitHub para lo que va a validar, y `success` ("omitido") para lo que no cambió.

## Optimizaciones

| Estrategia | Implementación |
|------------|----------------|
| **Ejecución paralela** | Dos niveles: backend ‖ frontend en dependencias y 4 chequeos simultáneos en calidad; imágenes Docker en paralelo |
| **Cache** | venv por hash de `requirements.txt`, `node_modules` por hash de `package-lock.json` (restaurado con hardlinks), caches de pip, npm y `.next/cache`, y capas de BuildKit |
| **Ejecución selectiva** | `when { branch … }`, `changeRequest()` y detección de cambios por módulo; `disableConcurrentBuilds(abortPrevious: true)` cancela builds obsoletos |
| **Modular y reutilizable** | Shared Library `fcore-lib` (`jenkins/shared-library`). El Jenkinsfile carga la versión de su propia rama, así los cambios a la librería se prueban antes de llegar a `main` |

Medición en la rama `feature/jenkins-optimizacion`: **152 s sin cache → 53 s con cache**. Las dependencias bajaron de 97 s a menos de 5 s.

### Shared Library `fcore-lib`

| Paso | Uso |
|------|-----|
| `fcoreContext` | Decide el plan del build según la rama y los archivos cambiados |
| `ciCache` | `pythonVenv()`, `nodeModules()`, `restaurarNext()`, `guardarNext()` |
| `fcoreBackend` / `fcoreFrontend` | `install`, `lint`, `test` / `typecheck`, `build` |
| `fcoreSonar` | Análisis y quality gate (un proyecto por rama, porque la edición Community no analiza ramas) |
| `fcoreDocker` | `imagen(ctx, nombre, contexto, buildArgs)` |
| `fcoreModulo` | Registra el resultado de cada paso por módulo |
| `githubStatus` | Estados de commit en GitHub |
| `notificar` | Correo HTML |
| `resources/fcore/eslint-a-warnings.js` | Convierte ESLint JSON al formato de warnings-ng |

## Instalación

1. **Token de GitHub** (fine-grained, solo `fcore-soft-process`): *Contents* Read-only, *Pull requests* Read-only y *Commit statuses* Read and write.
2. **Gmail:** contraseña de aplicación (requiere verificación en 2 pasos).
3. Copia la plantilla y complétala:

   ```bash
   cp jenkins/.env.example jenkins/.env
   ```

4. Levanta el stack (Jenkins, SonarQube y `sonar-init`):

   ```bash
   docker compose -f jenkins/compose.yaml up -d --build
   ```

| Servicio | URL | Usuario |
|----------|-----|---------|
| Jenkins | <http://localhost:8081> | `JENKINS_ADMIN_USER` |
| SonarQube | <http://localhost:9000> | `admin` / `SONAR_ADMIN_PASSWORD` |

`sonar-init` configura SonarQube en cada arranque: clave de admin, token de Jenkins y webhook del quality gate. Si cambias `.env`, recrea los contenedores:

```bash
docker compose -f jenkins/compose.yaml up -d --force-recreate
```

## Demo del flujo

1. **Rama feature (selectiva + cache):** crea `feature/x` desde `dev` y cambia solo un archivo de `fe-fcore/`. En ≤ 2 min Jenkins corre solo el frontend, y el backend aparece "omitido" en GitHub.
2. **Quality gate:** en `bug-fix/x`, agrega un import sin usar en `BE-FCORE/fcore`. El build queda UNSTABLE y `fcore/backend` aparece ✖ en GitHub.
3. **PR → dev:** abre el PR. Se ve la validación del merge con `next build` y los checks en la pestaña del PR.
4. **dev:** al hacer merge, SonarQube analiza y llega el correo.
5. **PR dev → main:** al hacer merge se construyen las imágenes Docker.
6. **Fallo:** *Build with Parameters → SIMULAR_FALLO*. Llega el correo de FALLO y el ✖ en GitHub.

## Detener / limpiar

```bash
docker compose -f jenkins/compose.yaml down        # conserva historial, cache y análisis
docker compose -f jenkins/compose.yaml down -v     # borra también los volúmenes
```
