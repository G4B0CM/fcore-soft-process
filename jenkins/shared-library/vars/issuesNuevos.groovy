// Cantidad de issues nuevos (respecto del build de referencia) que registró warnings-ng
// para una herramienta de este build. Ej.: issuesNuevos('flake8')
int call(String id) {
    return contar(currentBuild.rawBuild, id)
}

@NonCPS
private static int contar(def build, String id) {
    def accion = build.getActions(io.jenkins.plugins.analysis.core.model.ResultAction).find { it.id == id }
    return accion ? accion.result.newSize : 0
}
