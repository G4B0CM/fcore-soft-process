# FCORE · Sistema de detección de fraude

![FCORE](FcoreLoginImage.png)

FCORE es una plataforma de detección de fraude transaccional para un escenario bancario en Ecuador (USD).
Combina tres fuentes de señal:

- un **motor de reglas** con un DSL propio;
- un **modelo de machine learning** (XGBoost);
- el **perfil de comportamiento** de cada cliente.

Con esas señales decide si una transacción se aprueba, se revisa o se declina. Las alertas se gestionan como casos de investigación.

El repositorio reúne el **código de la aplicación** (backend y frontend), su **CI/CD** (Jenkins, CircleCI y GitHub Actions) y los **laboratorios de Kubernetes** de la materia.

## Contenido

| Carpeta | Qué contiene |
|---|---|
| [`BE-FCORE/`](BE-FCORE) | API en Python (FastAPI) con Clean Architecture: entidades, casos de uso, repositorios, controladores y tests |
| [`fe-fcore/`](fe-fcore) | Interfaz web en Next.js 16 + React 19 + PrimeReact |
| [`jenkins/`](jenkins) · [`Jenkinsfile`](Jenkinsfile) | Jenkins como código (JCasC), shared library y SonarQube |
| [`.circleci/`](.circleci) | Pipeline de CircleCI con configuración dinámica, cache, paralelismo y notificaciones |
| [`.github/workflows/`](.github/workflows) | Tests y despliegue a EC2 con GitHub Actions |
| [`terraform/`](terraform) | Infraestructura en AWS (EC2 + Security Group) |
| `compose.prod.yaml` | Base de datos, backend y frontend en producción con Docker Compose |
| [`labs/`](labs) | Laboratorios de Kubernetes (ver abajo) |
| [`plataforma/`](plataforma) | Argo CD y Argo Rollouts con versiones fijas para los laboratorios |

## Arquitectura del backend

El backend sigue Clean Architecture: cada capa depende solo de la de adentro, y la infraestructura se conecta por interfaces.

```
presentation/api      controllers (FastAPI) · schemas (Pydantic) · dependencies (inyección)
        │
application           use_cases · services (rule_engine, decision_service) · interfaces (puertos)
        │
core                  entities · errors            ← sin dependencias externas
        ▲
infrastructure        database (SQLAlchemy + Unit of Work) · ml (XGBoost) · security (bcrypt, JWT)
                      strategies (evaluador de reglas) · config (entorno)
```

| Capa | Elementos |
|---|---|
| **Entidades** (`core/entities`) | `Transaction`, `Customer`, `Merchant`, `BehaviorProfile`, `Rule`, `Alert`, `Case`, `Analyst`, `Role`, `AuditMixin`; enums `TransactionChannel`, `RuleSeverity`, `AlertAction`, `CaseDecision` |
| **Casos de uso** (`application/use_cases`) | `ScoringUseCase` (decisión por reglas + modelo + comportamiento), `TransactionUseCases`, `AlertUseCases`, `CaseUseCases` (abrir caso desde una alerta, notas, resolución), `BehaviorUseCases`, `AuthUseCase` (login, refresh, logout), CRUD de analistas, roles, clientes, comercios y reglas |
| **Servicios** (`application/services`) | `RuleEngine` (evalúa el DSL de reglas) y `DecisionService` (combina señales en una acción) |
| **Puertos** (`application/interfaces`) | Repositorios, `IUnitOfWork`, `IModelScorer`, `IRuleEvaluator`, `IPasswordHasher`, `ITokenProvider` |
| **Adaptadores** (`infrastructure`) | Repositorios SQLAlchemy sobre PostgreSQL/TimescaleDB, `XgbScorer`, `BcryptPasswordHasher`, `JwtTokenService`, `SimpleEvalEvaluator` |
| **API** (`presentation/api`) | 11 controladores: `auth`, `analysts`, `roles`, `customers`, `merchants`, `transactions`, `behavior`, `rules`, `alerts`, `cases`, `scoring` |

Documentación interactiva de la API: `http://localhost:8000/docs`.

## Frontend

Next.js con App Router. La sesión viaja en cookies HTTP-only y las rutas `app/api/*` hacen de proxy al backend.

| Módulo (`app/(protected)/`) | Función |
|---|---|
| `dashboard` | KPIs, dinero en fraude, comercios con más declinadas, reglas más disparadas |
| `transactions` · `scoring` | Registro de transacciones y prueba del scoring en vivo |
| `alerts` · `cases` | Bandeja de alertas y tablero de casos con notas y resolución |
| `behavior` | Perfil de comportamiento por cliente |
| `rules` | Constructor visual del DSL de reglas |
| `customers` · `merchants` · `analysts` · `roles` | Mantenimiento de catálogos y usuarios (RBAC) |

## Puesta en marcha local

Requisitos: Python 3.11, Node 22, Docker Desktop.

**1. Configuración.** Ningún secreto se versiona: cada componente tiene su plantilla.

```bash
cp BE-FCORE/.env.example BE-FCORE/.env          # completa POSTGRES_PASSWORD y SECRET_KEY
cp fe-fcore/.env.example fe-fcore/.env.local
```

El backend no arranca sin `POSTGRES_PASSWORD` ni `SECRET_KEY`: falla con un mensaje que indica qué variable falta. Toda la configuración se lee en [`BE-FCORE/fcore/infrastructure/config.py`](BE-FCORE/fcore/infrastructure/config.py).

**2. Backend.**

```bash
cd BE-FCORE
docker compose up -d                      # TimescaleDB en el puerto 5433
python -m venv .venv && .venv/Scripts/activate   # en Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
python init_db.py                         # tablas e hypertable de transacciones
python seed_data.py                       # roles, admin C0000001, clientes, comercios y reglas
uvicorn fcore.main:app --reload           # http://localhost:8000
```

La clave del admin `C0000001` es la de `SEED_ADMIN_PASSWORD`. Si se deja vacía, el seed genera una aleatoria y la muestra una sola vez.

**3. Frontend.**

```bash
cd fe-fcore
npm ci
npm run dev                               # http://localhost:3000
```

**Tests del backend:**

```bash
cd BE-FCORE
SECRET_KEY=test ALGORITHM=HS256 PYTHONPATH=. python -m pytest tests -q
```

## Producción

`compose.prod.yaml` levanta la base, el backend y el frontend con las variables de un `.env` en la raíz (plantilla: [`.env.example`](.env.example)).

El workflow [`deploy.yml`](.github/workflows/deploy.yml) ejecuta los tests en cada push. El despliegue por SSH a EC2 corre solo si la variable de repositorio `DEPLOY_ENABLED` vale `true` y existen los secretos `EC2_HOST`, `EC2_SSH_KEY` y `PROD_ENV_FILE`.

## CI/CD

- **Jenkins** ([`jenkins/README.md`](jenkins/README.md)): Jenkins como código, pipeline multibranch con GitFlow, etapas en paralelo, cache, análisis de calidad con SonarQube y estados en GitHub.
- **CircleCI** ([`.circleci/`](.circleci)): configuración dinámica por rutas cambiadas, workspaces, reparto de tests por tiempos y notificaciones por correo.

Las credenciales de ambos se cargan desde archivos `.env` locales o contextos del proveedor; en el repositorio solo hay plantillas.

## Laboratorios de Kubernetes

| Laboratorio | Tema |
|---|---|
| [`labs/01-deployment-replicaset-grafana`](labs/01-deployment-replicaset-grafana) | Deployment y ReplicaSet con Grafana, PostgreSQL y Prometheus |
| [`labs/02-argocd-gitops`](labs/02-argocd-gitops) | Despliegue GitOps con Argo CD y autoescalado (HPA) |
| [`labs/03-argo-rollouts`](labs/03-argo-rollouts) | Despliegue progresivo Canary y Blue-Green con Argo Rollouts |

```bash
minikube start --driver=docker --cpus=4 --memory=6144 --addons=ingress,metrics-server
```

## Seguridad y convenciones

- Secretos fuera de Git: `.env` y credenciales ignorados por `.gitignore`; solo se versionan plantillas `*.example`. Los `.dockerignore` evitan que entren a las imágenes.
- Sin claves por defecto en el código: las variables obligatorias fallan de inmediato si faltan.
- Versiones de imágenes y herramientas fijadas, finales de línea LF (`.gitattributes`) y formato común (`.editorconfig`).
- Commits con [Conventional Commits](https://www.conventionalcommits.org/es/).

## Autor

Gabriel Calderón ([G4B0CM](https://github.com/G4B0CM)). Licencia MIT.
