// Correo HTML con el resultado del build. Se envía siempre si falla o queda inestable;
// los éxitos solo en dev, main y PRs, para no llenar la bandeja con cada push de feature.
void call(Map ctx) {
    String resultado = currentBuild.currentResult
    String destinatarios = env.NOTIFY_RECIPIENTS?.trim()
    if (!destinatarios) {
        echo 'NOTIFY_RECIPIENTS no está definido: se omite el correo.'
        return
    }
    if (resultado == 'SUCCESS' && !(ctx?.rama in ['main', 'dev']) && !env.CHANGE_ID) {
        echo "Éxito en ${env.BRANCH_NAME}: sin correo (solo dev, main y PRs notifican éxitos)."
        return
    }

    Map estilos = [SUCCESS: ['ÉXITO', '#2e7d32'], UNSTABLE: ['INESTABLE', '#f9a825'],
                   FAILURE: ['FALLO', '#c62828'], ABORTED: ['ABORTADO', '#616161']]
    List estilo = estilos.get(resultado, [resultado, '#616161'])
    String sha = ctx?.sha ? ctx.sha.take(8) : '-'
    String origen = env.CHANGE_ID ? "PR #${env.CHANGE_ID}: ${env.CHANGE_BRANCH} → ${env.CHANGE_TARGET}" : env.BRANCH_NAME

    String filas = ''
    for (String m in ['backend', 'frontend']) {
        String valor = !ctx?.plan?.containsKey(m) ? 'omitido (sin cambios)' :
                       (m in ctx.fallidos) ? '<b style="color:#c62828">falló</b>' :
                       (m in ctx.inestables) ? '<b style="color:#f9a825">issues nuevos</b>' : ctx.plan[m].join(' → ')
        filas += "<tr><td><b>${m.capitalize()}</b></td><td>${valor}</td></tr>"
    }
    if (ctx?.sonar) {
        filas += "<tr><td><b>SonarQube</b></td><td>${ctx.sonarGate ?: 'sin resultado'}" +
                 (ctx.sonarUrl ? " · <a href=\"${ctx.sonarUrl}\">ver análisis</a>" : '') + '</td></tr>'
    }
    if (ctx?.imagenes) {
        filas += "<tr><td><b>Imágenes</b></td><td>${ctx.imagenes.join(', ')}</td></tr>"
    }

    // Los ${...} entre comillas simples son tokens de Email Extension: se expanden al enviar
    String cuerpo = """
        <h2 style="color:${estilo[1]}">FCORE CI · ${estilo[0]}</h2>
        <table cellpadding="4">
          <tr><td><b>Origen</b></td><td>${origen}</td></tr>
          <tr><td><b>Commit</b></td><td>${sha}</td></tr>
          <tr><td><b>Plan</b></td><td>${ctx?.motivo ?: '-'}</td></tr>
          ${filas}
          <tr><td><b>Duración</b></td><td>${currentBuild.durationString.replace(' and counting', '')}</td></tr>
          <tr><td><b>Tests</b></td><td>""" +
        '${TEST_COUNTS,var="pass"} OK / ${TEST_COUNTS,var="fail"} fallidos / ${TEST_COUNTS,var="total"} total' + """</td></tr>
        </table>
        <p><a href="${env.BUILD_URL}">Ver build</a> · <a href="${env.BUILD_URL}console">Ver log completo</a></p>
    """
    if (resultado != 'SUCCESS') {
        cuerpo += '<h3>Tests fallidos</h3>${FAILED_TESTS}' +
                  '<h3>Últimas líneas del log</h3><pre>${BUILD_LOG,maxLines=60,escapeHtml=true}</pre>'
    }

    emailext(to: destinatarios, mimeType: 'text/html', body: cuerpo,
             subject: "[FCORE CI] ${estilo[0]}: ${origen} (${sha})")
}
