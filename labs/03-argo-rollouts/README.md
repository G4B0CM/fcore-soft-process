# Despliegue progresivo con Argo Rollouts: Canary y Blue-Green

**Autor:** Gabriel Calderón · **Repositorio:** https://github.com/G4B0CM/fcore-soft-process (carpeta `labs/03-argo-rollouts`)

Se libera una aplicación por etapas con **Argo Rollouts**, sin cortes para los usuarios. Hay dos estrategias:

- **Canary:** el tráfico pasa a la versión nueva de 20 % en 20 %.
- **Blue-Green:** la versión nueva se prueba aparte y entra de golpe al promoverla.

Las dos estrategias se gestionan por **GitOps**: cada versión nueva es un commit en este repositorio, Argo CD la sincroniza y Argo Rollouts ejecuta el despliegue. Se simuló una versión defectuosa para demostrar el abort y el rollback.

## Resultados medidos

| Prueba | Resultado |
|---|---|
| Canary v1 → v2, tráfico real en cada etapa | 20 % · 39,5 % · 55,5 % · 79 % · 100 % (sobre 200 peticiones por etapa) |
| Versión defectuosa v3 en 20 % | 55 de 300 peticiones con HTTP 500, todas en el tramo canary |
| Abort del canary | Peso canary a 0 en segundos; después, 200 de 200 peticiones a v2 sin errores |
| Rollback del canary por Git (`git revert`) | Healthy al instante, sin repetir etapas (`rollbackWindow`) |
| Blue-Green v2 en preview | Usuarios en v1 al 100 %; preview en v2 al 100 % |
| Rollback Blue-Green tras promover | 500 de 500 peticiones con HTTP 200 durante el cambio (v2 → v1) |

## Cumplimiento de las condiciones

| Condición | Implementación | Evidencia |
|---|---|---|
| Recurso `Rollout` en lugar de `Deployment` | `canary/rollout.yaml` y `blue-green/rollout.yaml` (`kind: Rollout`) | capturas 04, 05 |
| Canary con incrementos de 20 % | `setWeight` 20 → 40 → 60 → 80 → 100 sobre Ingress NGINX | capturas 07–19 |
| Pausas entre etapas | Un paso `pause` después de cada `setWeight` | captura 05 (pasos) |
| Duración de pausa para validar | `pause: { duration: 2m }` en 40 % y 60 % | captura 13 (avance automático a los 2 min) |
| Imágenes distintas para v1 y v2 | v1 `argoproj/rollouts-demo:blue`, v2 `argoproj/rollouts-demo:yellow` | capturas 06, 19 |
| Promoción manual | `pause: {}` indefinido en 20 % y 80 %; Blue-Green con `autoPromotionEnabled: false` | capturas 11, 18, 33 |
| Rollback ante un problema | v3 `bad-red` con errores HTTP 500 → `abort` + `git revert`; rollback Blue-Green tras promover | capturas 20–27, 36–38 |

## Conceptos

| Objeto | Qué aporta frente a un Deployment |
|---|---|
| **Rollout** | Reemplaza al Deployment: mismo `template` de pods, pero con estrategias por etapas, pausas, promoción manual, abort y rollback inmediato |
| **Canary** | La versión nueva recibe un porcentaje del tráfico que crece por etapas; si falla, solo afecta a ese porcentaje |
| **Blue-Green** | La versión nueva corre completa junto a la actual; se valida por un Service de preview y el cambio para los usuarios es instantáneo |
| **Traffic routing (NGINX)** | Argo Rollouts crea un Ingress canary con `canary-weight`: el porcentaje es exacto y no depende del número de pods |

**Usos:** liberar cambios de riesgo (nuevas funcionalidades, migraciones, dependencias) exponiéndolos primero a una fracción de usuarios. También cuando se necesita una ventana de validación por QA antes de abrir la versión a todos, o un rollback en segundos sin reconstruir nada.

## Arquitectura

```
                 git push (cambio de imagen)
desarrollador ─────────────────────────────► GitHub: fcore-soft-process
                                                   │  Argo CD sincroniza (auto-sync + selfHeal)
                                                   ▼
                    ┌──────────────── Argo Rollouts (controlador) ───────────────┐
                    │                                                            │
 Canary:   Ingress canary.fcore.test ──► Service stable ──► ReplicaSet v(n)     │
                    └─ Ingress canary (peso N %) ──► Service canary ──► ReplicaSet v(n+1)
                                                                                 │
 Blue-Green: bluegreen.fcore.test ─────────► Service active ──► ReplicaSet azul  │
             preview.bluegreen.fcore.test ─► Service preview ─► ReplicaSet verde ┘

 Operación: kubectl argo rollouts promote | abort   ·   dashboard: rollouts.fcore.test
```

## Archivos

| Archivo | Contenido |
|---|---|
| `canary/rollout.yaml` | Rollout canary: 5 réplicas, pasos de 20 %, pausas manuales y de 2 min, `rollbackWindow` |
| `canary/services.yaml` | Services `stable` y `canary` (Argo Rollouts les fija el hash de cada ReplicaSet) |
| `canary/ingress.yaml` | Ingress estable `canary.fcore.test`; el canary lo crea Argo Rollouts |
| `blue-green/rollout.yaml` | Rollout blue-green: preview, promoción manual, la versión anterior sigue encendida 10 min |
| `blue-green/services.yaml` · `ingress.yaml` | Services `active` y `preview`, hosts `bluegreen.fcore.test` y `preview.bluegreen.fcore.test` |
| `argocd/*.yaml` | Applications de Argo CD con auto-sync, selfHeal y reintentos |
| `scripts/medir-trafico.sh` | Mide el reparto real de tráfico y los errores HTTP a través del Ingress |
| `../../plataforma/` | Argo CD v3.6.4 y Argo Rollouts v1.10.2 (controlador + dashboard) con versiones fijas |

## Puesta en marcha

```bash
minikube start --driver=docker --cpus=4 --memory=6144 --addons=ingress,metrics-server

# Plataforma (desde la raíz del repositorio). --server-side: las CRD superan el límite de apply clásico
kubectl apply -k plataforma/argo-rollouts --server-side --force-conflicts
kubectl apply -k plataforma/argocd --server-side --force-conflicts

# Plugin de kubectl: https://github.com/argoproj/argo-rollouts/releases/tag/v1.10.2
kubectl argo rollouts version

# Aplicaciones: Argo CD crea los namespaces y despliega v1 desde Git
kubectl apply -f labs/03-argo-rollouts/argocd/
```

Acceso desde el navegador (driver Docker en Windows o macOS): ejecuta `minikube tunnel` y agrega al archivo `hosts`:

```
127.0.0.1 canary.fcore.test bluegreen.fcore.test preview.bluegreen.fcore.test rollouts.fcore.test argocd.fcore.test
```

Usuario de Argo CD: `admin`. La contraseña inicial se lee del clúster y no se guarda en el repositorio:
`kubectl -n argocd get secret argocd-initial-admin-secret -o jsonpath="{.data.password}"` (en base64).

![Plataforma](capturas/01-plataforma.png)
![Estado inicial](capturas/02-estado-inicial.png)
![Aplicaciones en Argo CD](capturas/03-argocd-aplicaciones.png)
![Árbol de la app canary en v1](capturas/04-argocd-canary-v1.png)
![Pasos del canary en el dashboard](capturas/05-dashboard-canary-v1.png)
![v1 en la aplicación](capturas/06-demo-canary-v1.png)

## 1. Canary: v1 → v2

Se publica v2 con un commit que cambia la imagen. Argo CD lo sincroniza y el Rollout se detiene en 20 %. Argo CD muestra la aplicación como **Suspended**: espera la validación.

```bash
# commit: image: argoproj/rollouts-demo:yellow
kubectl argo rollouts get rollout web-canary -n rollouts-canary
scripts/medir-trafico.sh canary.fcore.test 200
```

![Canary 20 %](capturas/07-canary-20.png)
![Dashboard 20 %](capturas/08-dashboard-canary-20.png)
![Argo CD Suspended](capturas/09-argocd-canary-20.png)
![Aplicación 20 %](capturas/10-demo-canary-20.png)

**Promoción manual a 40 %.** Las pausas de 40 % y 60 % duran 2 min. Durante esa ventana se valida y se puede abortar; si no se hace nada, el Rollout avanza solo.

```bash
kubectl argo rollouts promote web-canary -n rollouts-canary
```

![Canary 40 %](capturas/11-canary-40.png)
![Aplicación 40 %](capturas/12-demo-canary-40.png)
![Canary 60 %](capturas/13-canary-60.png)
![Dashboard 60 %](capturas/14-dashboard-canary-60.png)

En **80 %** hay otra pausa indefinida: la última validación manual antes de pasar a todos los usuarios.

![Canary 80 %](capturas/15-canary-80.png)
![Aplicación 80 %](capturas/16-demo-canary-80.png)
![Dashboard 80 %](capturas/17-dashboard-canary-80.png)
![Canary 100 %](capturas/18-canary-100.png)
![Aplicación 100 %](capturas/19-demo-canary-100.png)

## 2. Problema simulado y rollback del canary

Se publica v3 con la imagen `bad-red`, que responde con errores. En la etapa de 20 % la medición muestra HTTP 500 solo en el tramo canary: el 80 % de los usuarios sigue en v2 sin afectación.

![v3 con errores](capturas/20-canary-v3-problema.png)
![Aplicación con errores](capturas/21-demo-canary-v3-problema.png)

**Abort.** El peso canary vuelve a 0 y todo el tráfico regresa a v2. La primera medición coincidió con la recarga de NGINX y registró 8 errores en los primeros segundos. Con el peso ya en 0, la segunda medición dio 200 de 200 en v2.

```bash
kubectl argo rollouts abort web-canary -n rollouts-canary
```

![Abort](capturas/22-canary-abort.png)
![Dashboard abortado](capturas/23-dashboard-canary-abort.png)
![Argo CD Degraded](capturas/24-argocd-canary-abort.png)

**Rollback definitivo con Git.** El abort protege a los usuarios, pero Git sigue declarando v3. Con GitOps el rollback correcto es `git revert`. Como v2 está dentro de `rollbackWindow`, el Rollout vuelve a Healthy de inmediato, sin repetir las etapas.

```bash
git revert <commit de v3> && git push
```

![Rollback por Git](capturas/25-canary-rollback-git.png)
![Argo CD tras el rollback](capturas/26-argocd-canary-rollback.png)
![Aplicación tras el rollback](capturas/27-demo-canary-rollback.png)

> **¿Por qué no `kubectl argo rollouts undo`?** Funciona y hace lo mismo cuando no hay GitOps, pero cambia el Rollout en el clúster sin cambiar Git. Con `selfHeal` activado, Argo CD restauraría la versión declarada en Git. Por eso se combinan `abort`, que protege en segundos, y `git revert`, que fija el estado deseado.

## 3. Blue-Green: v1 → v2 y rollback

v2 se levanta completa en **preview**. Los usuarios siguen en v1 (azul) y QA valida v2 (amarillo) en su propio host. Los Services apuntan cada uno al hash de su ReplicaSet.

![Preview](capturas/28-bluegreen-preview.png)
![Dashboard preview](capturas/29-dashboard-bluegreen-preview.png)
![Usuarios en v1](capturas/30-demo-bluegreen-activo.png)
![Preview en v2](capturas/31-demo-bluegreen-preview.png)
![Argo CD Suspended](capturas/32-argocd-bluegreen-preview.png)

**Promoción manual:** el Service activo cambia de golpe a v2. v1 sigue encendida 10 min (`scaleDownDelaySeconds`) para poder volver al instante.

```bash
kubectl argo rollouts promote web-bluegreen -n rollouts-bluegreen
```

![Promovido](capturas/33-bluegreen-promote.png)
![Dashboard promovido](capturas/34-dashboard-bluegreen-promovido.png)
![Aplicación promovida](capturas/35-demo-bluegreen-promovido.png)

**Rollback tras promover.** Se simula un problema detectado en producción y se revierte el commit de v2. Mientras tanto se midió el tráfico de forma continua: 500 de 500 peticiones con HTTP 200, 98 en v2 y 402 ya en v1. El cambio fue instantáneo porque v1 seguía encendida.

![Rollback blue-green](capturas/36-bluegreen-rollback.png)
![Dashboard rollback](capturas/37-dashboard-bluegreen-rollback.png)
![Argo CD rollback](capturas/38-argocd-bluegreen-rollback.png)

## Estado final

Canary en v2 y Blue-Green de vuelta en v1. Ambas aplicaciones quedaron **Synced** y **Healthy**, con Git como fuente de verdad. El historial de commits de esta carpeta es la bitácora del despliegue: v1, v2, v3 defectuosa, revert de v3, v2 blue-green y revert de v2 blue-green.

![Estado final](capturas/39-estado-final.png)
![Argo CD final](capturas/40-argocd-final.png)

## Decisiones de diseño

- **Ingress NGINX en lugar de pesos por número de pods.** Sin traffic routing, el 20 % se aproxima con réplicas y depende del balanceo de kube-proxy. Con NGINX el peso es exacto e independiente de las réplicas.
- **Pausas mixtas.** Las pausas indefinidas en 20 % (primer contacto con usuarios) y 80 % (antes de todos) obligan a una decisión humana. Las de 2 min en 40 % y 60 % dan una ventana de validación sin bloquear el avance.
- **`rollbackWindow: 3`.** Volver a una versión reciente es inmediato y no repite etapas ni preview.
- **`scaleDownDelaySeconds: 600` en Blue-Green.** La versión anterior queda encendida 10 min tras promover; el rollback es solo cambiar el selector del Service.
- **Plataforma versionada.** Argo CD y Argo Rollouts se instalan con versiones fijas desde `plataforma/`, así el laboratorio se reproduce igual en el futuro.

## Problemas encontrados

| Problema | Causa | Solución |
|---|---|---|
| `metadata.annotations: Too long` al instalar Argo Rollouts | Las CRD superan el límite de 256 KB de la anotación de `kubectl apply` clásico | `kubectl apply --server-side`, documentado en la kustomization de `plataforma/` |
| Argo CD agotó los reintentos al crear las apps | Los namespaces de una prueba anterior aún se estaban borrando | Política `retry` con espera creciente en las Applications |
| 8 errores en la primera medición tras el abort | NGINX tarda unos segundos en recargar la configuración del Ingress canary | Esperado: la segunda medición dio 0 errores. Con análisis automático (`AnalysisTemplate`) el abort ocurriría antes de que un humano lo note |

## Limpieza

```bash
kubectl delete -f labs/03-argo-rollouts/argocd/
kubectl delete namespace rollouts-canary rollouts-bluegreen
```
