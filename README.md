# FCORE · Proceso de software y despliegue en Kubernetes

Laboratorios de la materia, organizados para que cada uno se pueda desplegar por separado
en Minikube. Los manifiestos de `labs/02` y `labs/03` los sincroniza Argo CD directamente
desde este repositorio (GitOps).

| Laboratorio | Tema | Objetos clave |
|---|---|---|
| [`labs/01-deployment-replicaset-grafana`](labs/01-deployment-replicaset-grafana) | Deployment y ReplicaSet con Grafana, PostgreSQL y Prometheus | Deployment, ReplicaSet, Service NodePort, rolling update, rollback |
| [`labs/02-argocd-gitops`](labs/02-argocd-gitops) | Despliegue GitOps con Argo CD y autoescalado | Application, Automated Sync, HPA |
| [`labs/03-argo-rollouts`](labs/03-argo-rollouts) | Despliegue progresivo Canary y Blue-Green | Rollout, Ingress NGINX, promoción manual, abort y rollback |

## Requisitos comunes

- Docker Desktop y Minikube (driver `docker`) con los addons `ingress` y `metrics-server`
- `kubectl` y, para el laboratorio 03, el plugin `kubectl argo rollouts`

```bash
minikube start --driver=docker --cpus=4 --memory=6144 --addons=ingress,metrics-server
```

## Credenciales

Ningún secreto se versiona. Los laboratorios que necesitan credenciales incluyen una
plantilla `*.example`; cópiala sin el sufijo, cambia los valores y despliega. El archivo
real queda excluido por `.gitignore`.

## Convenciones

- Versiones de herramientas e imágenes fijadas (nada de `latest` en la plataforma).
- Finales de línea LF (`.gitattributes`) y formato común (`.editorconfig`).
- Mensajes de commit con [Conventional Commits](https://www.conventionalcommits.org/es/).
