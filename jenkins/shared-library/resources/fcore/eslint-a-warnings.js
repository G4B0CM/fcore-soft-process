// Convierte el reporte JSON de ESLint al formato nativo de warnings-ng (issues()).
// Uso: node eslint-a-warnings.js <eslint.json> <salida.json>
const fs = require('fs');
const path = require('path');

const [entrada, salida] = process.argv.slice(2);
const raiz = process.env.WORKSPACE || process.cwd();
const reporte = JSON.parse(fs.readFileSync(entrada, 'utf8'));

const issues = reporte.flatMap((archivo) =>
  archivo.messages.map((m) => ({
    fileName: path.relative(raiz, archivo.filePath),
    lineStart: m.line || 1,
    lineEnd: m.endLine || m.line || 1,
    columnStart: m.column || 1,
    columnEnd: m.endColumn || m.column || 1,
    severity: m.severity === 2 ? 'ERROR' : 'NORMAL',
    category: (m.ruleId || 'eslint').split('/')[0],
    type: m.ruleId || 'parse-error',
    message: m.message,
  }))
);

fs.writeFileSync(salida, JSON.stringify({ issues }));
console.log(`ESLint: ${issues.length} issues convertidos para warnings-ng`);
