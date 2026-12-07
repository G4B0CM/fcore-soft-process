// Empaquetado: construye una imagen con el daemon Docker del host (socket montado).
// BuildKit reutiliza capas entre builds: si las dependencias no cambian, solo se rehace el código.
void imagen(Map ctx, String nombre, String contexto, Map buildArgs = [:]) {
    String tag = ctx.sha.take(8)
    String args = buildArgs.collect { k, v -> "--build-arg ${k}=${v}" }.join(' ')
    sh label: "docker build ${nombre}", script: "DOCKER_BUILDKIT=1 docker build ${args} " +
        "--label org.opencontainers.image.revision=${ctx.sha} -t ${nombre}:${tag} -t ${nombre}:latest ${contexto}"
    ctx.imagenes << "${nombre}:${tag}".toString()
}
