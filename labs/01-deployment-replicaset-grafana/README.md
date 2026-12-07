# Deployment y ReplicaSet en Kubernetes con Grafana

**Autor:** Gabriel Calderón · Introducción a Kubernetes (UDLA)
**Repositorio:** https://github.com/G4B0CM/fcore-soft-process (carpeta `labs/01-deployment-replicaset-grafana`)

Laboratorio que despliega **Grafana** con 3 réplicas en Minikube usando **Deployment** y **ReplicaSet**, lo expone con un **Service NodePort** y lo monitorea con un dashboard propio que muestra en vivo cómo Kubernetes administra las réplicas.

| Prueba | Resultado medido |
|---|---|
| Auto-recuperación | El ReplicaSet recreó el pod eliminado en el mismo segundo |
| Escalado | 3 → 5 → 2 → 3 réplicas |
| Rolling update 11.2.0 → 11.2.10 | 75/75 peticiones con HTTP 200 durante la actualización |
| Rollback | Se reactivó el ReplicaSet original |
| Reinicio progresivo con `preStop` | 120/120 peticiones con HTTP 200 directo al NodePort |

## Conceptos

| Objeto | Qué hace | Qué resuelve |
|---|---|---|
| **Pod** | Ejecuta contenedores; si muere, nadie lo recrea | Unidad mínima de ejecución |
| **ReplicaSet** | Mantiene siempre N pods idénticos | Alta disponibilidad y auto-recuperación |
| **Deployment** | Crea y administra ReplicaSets | Escalado, actualización sin caída y rollback |
| **Service** | Dirección estable que reparte el tráfico entre pods listos | Acceso y balanceo |

`Deployment → ReplicaSet → Pods`. Cada cambio en la plantilla del Deployment crea un ReplicaSet nuevo; el anterior se conserva con 0 pods para poder volver a él.

**Usos:** alta disponibilidad, escalado horizontal (manual o con HorizontalPodAutoscaler), actualizaciones sin caída, rollback inmediato. Casos típicos: APIs web, frontends, microservicios y paneles de monitoreo como Grafana. Las bases de datos, que guardan estado, van con 1 réplica y volumen persistente, o con un StatefulSet.

## Arquitectura

```
navegador ──► Service grafana-svc (NodePort 30300) ──► Deployment grafana ──► ReplicaSet ──► 3 pods Grafana
                                                                                                │
   Secret (credenciales) · ConfigMaps (datasources y dashboards)                                 │ usuarios, sesiones
                                                                                                ▼
                                  Service postgres ──► Deployment postgres (1 réplica) ──► PVC 1Gi

kube-state-metrics (estado de Deployments, ReplicaSets y Pods) ──┐
métricas /metrics de cada réplica de Grafana ─────────────────────┴──► Prometheus ──► dashboard de Grafana
```

- **PostgreSQL compartido:** por defecto Grafana guarda todo en SQLite dentro de cada pod. Con varias réplicas, cada una tendría sus propias sesiones y el usuario perdería la sesión al cambiar de pod. Con la base compartida, las réplicas quedan sin estado.
- **Monitoreo:** kube-state-metrics y Prometheus, con permisos de solo lectura limitados al namespace (`Role`, no `ClusterRole`).

## Archivos

| Archivo | Contenido |
|---|---|
| `kustomization.yaml` | Aplica todo en el namespace `lab-grafana` |
| `namespace.yaml` | Namespace `lab-grafana` |
| `credenciales.env.example` | Plantilla de credenciales; el Secret se genera con `secretGenerator` desde `credenciales.env` (no versionado) |
| `postgres.yaml` | PVC, Deployment de PostgreSQL (estrategia `Recreate`) y Service ClusterIP |
| `monitoreo.yaml` | RBAC, kube-state-metrics y Prometheus |
| `grafana-provisioning.yaml` | Datasources (Prometheus, PostgreSQL, TestData) y dos dashboards |
| `deployment.yaml` | Grafana: 3 réplicas, rolling update `maxUnavailable: 0` / `maxSurge: 1`, sondas, `preStop`, límites |
| `service.yaml` | Service NodePort 30300 |

## Despliegue

```bash
minikube start --driver=docker
cp credenciales.env.example credenciales.env   # y cambia las claves
kubectl apply -k .
kubectl rollout status deployment/grafana -n lab-grafana
minikube service grafana-svc -n lab-grafana      # abre el túnel y muestra la URL
```

Usuario y contraseña: los definidos en `credenciales.env`. Con el driver Docker en Windows, el NodePort no es accesible directamente desde el host; `minikube service` abre un túnel hacia el puerto 30300 del nodo.

![Nodo](capturas/01-nodes.png)
![Apply](capturas/02-apply.png)

La cadena de dueños confirma la relación: cada pod fue creado por el ReplicaSet y el ReplicaSet por el Deployment.

![Recursos](capturas/03-recursos.png)

> En el **primer arranque** dos réplicas se reinician: las 3 intentan crear las tablas a la vez y Grafana protege las migraciones con un bloqueo de PostgreSQL que no espera (`pg_try_advisory_lock`). La réplica que no lo obtiene termina y Kubernetes la reinicia hasta que todo converge.

![Login](capturas/04-grafana-login.png)
![Datasources](capturas/04-grafana-datasources.png)

## Dashboard "Deployment y ReplicaSet en vivo"

Página de inicio de Grafana, aprovisionada desde un ConfigMap. Paneles: réplicas deseadas y disponibles, ReplicaSets en el historial, reinicios, pods por ReplicaSet, peticiones HTTP y memoria por réplica, y la tabla de pods con su ReplicaSet.

![Dashboard inicial](capturas/10-dashboard-inicial.png)

## Pruebas

### Auto-recuperación
```bash
kubectl delete pod <pod> -n lab-grafana
```
![Self-healing](capturas/05-self-healing.png)
![Dashboard self-healing](capturas/11-dashboard-self-healing.png)

### Escalado
```bash
kubectl scale deployment grafana --replicas=5 -n lab-grafana
kubectl scale deployment grafana --replicas=2 -n lab-grafana
kubectl scale deployment grafana --replicas=3 -n lab-grafana
```
![Escalado](capturas/06-escalado.png)
![Dashboard escalado](capturas/12-dashboard-escalado.png)

### Rolling update
```bash
kubectl set image deployment/grafana grafana=grafana/grafana:11.2.10 -n lab-grafana
```
El ReplicaSet nuevo sube de 1 en 1 mientras el anterior baja; las réplicas disponibles nunca bajan de 3.

![Rolling update](capturas/07-rolling-update.png)
![Dashboard rolling update](capturas/13-dashboard-rolling-update.png)

### Rollback
```bash
kubectl rollout history deployment/grafana -n lab-grafana
kubectl rollout undo deployment/grafana -n lab-grafana
```
Kubernetes reactiva el ReplicaSet original en lugar de crear uno nuevo.

![Rollback](capturas/08-rollback.png)
![Dashboard rollback](capturas/14-dashboard-rollback.png)

### Apagado ordenado con `preStop`
Durante el rollback se perdió 1 petición: un pod que se apagaba recibió tráfico antes de salir de los endpoints. Se agregó un hook `preStop` (5 s) y, con todos los pods ya con el hook, un reinicio progresivo completo no perdió ninguna petición (120/120 directo al NodePort y 98/98 por el túnel).

![preStop](capturas/09-prestop.png)

### Estado final
![Estado final](capturas/16-estado-final.png)
![Dashboard final](capturas/15-dashboard-final.png)

## Problemas encontrados

| Problema | Causa | Solución |
|---|---|---|
| Sesión perdida (`user token not found`) con varias réplicas | SQLite propia en cada pod | PostgreSQL compartido |
| El Service no respondía | `sessionAffinity: ClientIP` usa el módulo `recent` de iptables, ausente en el kernel de WSL2 | Quitar la afinidad (innecesaria con estado compartido) |
| Pods reiniciados al arrancar a la vez | Bloqueo de migraciones de Grafana que no espera en PostgreSQL | Rolling update de a un pod; en el primer arranque Kubernetes reinicia y converge |
| 1 petición perdida al apagar un pod | El pod cerraba antes de salir de los endpoints | Hook `preStop` |
| Sondas fallando por timeout | Límite de CPU de 300m | Límite de 1 CPU y sonda de liveness |

Grafana 11.2 registra al iniciar `plugin xychart is already registered`: es un error conocido de esa imagen y no afecta el funcionamiento.

## Limpieza
```bash
kubectl delete namespace lab-grafana
minikube stop
```
