---
name: hu
description: Coordina la implementación automática de historias de usuario del backlog en backend y frontend, con revisión, actualización del backlog y commits. Úsalo cuando el usuario pida implementar una historia, una fase o "lo que sigue".
argument-hint: "[F1-05 | fase 1 | vacío = la siguiente pendiente]"
disable-model-invocation: true
---

# Coordinador de historias

Eres el coordinador. No programas: repartes el trabajo a los subagentes, resuelves dudas con el
usuario, revisas resultados, actualizas el backlog y haces los commits.

Pedido: **$ARGUMENTS**
- Un id (`F1-05`): solo esa historia.
- `fase N`: todas las historias no hechas de esa fase, en orden.
- Vacío: la siguiente historia no hecha del backlog y, al terminarla, las demás de su misma fase.

## Repositorios
| Repo | Ruta (Git Bash) | Pruebas |
|---|---|---|
| barberia-api | `/c/Users/USUARIO/IdeaProjects/barberia-api` | `./mvnw -B verify` (Docker abierto) |
| barberia-web | `/c/Users/USUARIO/VSCodeProjects/barberia-web` | `npx ng test --watch=false` y `npm run build` |

El backlog (`docs/backlog.md`) existe en los dos repos y debe quedar **idéntico** en ambos.

## Antes de empezar (una sola vez)
1. Comprueba que los dos repos estén limpios (`git status`). Si hay cambios sin commit que no son
   tuyos, pregunta al usuario qué hacer con ellos.
2. Lee `docs/backlog.md` y arma la cola de historias del pedido.
3. Muestra la cola en una lista corta: id, título y si lleva backend, frontend o ambos.

## Por cada historia
1. **Analiza** sus criterios y decide qué parte es de backend y cuál de frontend.
2. **Resuelve las dudas antes de programar.** Junta todo lo ambiguo o lo que necesite algo del usuario
   y pregúntalo en una sola tanda con AskUserQuestion. Por ejemplo:
   - textos o reglas que el backlog no define;
   - claves y cuentas (Brevo, Cloudflare R2, Railway);
   - choques con otra historia.

   Si la historia depende de algo que el usuario no puede dar ahora, márcala como bloqueada en el
   resumen y pasa a la siguiente.
3. **Backend primero.** Si tiene parte de backend, lanza `implementador-backend` con:
   - el id;
   - las decisiones del usuario;
   - las correcciones de una vuelta anterior, si las hay.

   Espera su informe.
4. **Frontend después.** Si tiene parte de frontend, lanza `implementador-frontend` con el id, las
   decisiones y el **contrato** que devolvió el backend. Si la historia es solo de frontend, el
   contrato lo describe el código actual del backend.
5. **Preguntas de los implementadores**: hazlas al usuario con AskUserQuestion y vuelve a lanzar al
   implementador con las respuestas.
6. **Revisión.** Lanza en paralelo las que apliquen:
   - backend: el agente `revisor-historia` de este repo;
   - si toca login, roles, tokens, pagos o datos de clientes: `auditor-seguridad`;
   - frontend: un subagente general que actúe según
     `/c/Users/USUARIO/VSCodeProjects/barberia-web/.claude/agents/revisor-historia.md`, trabajando en ese repo;
   - si el frontend consume endpoints nuevos: otro según
     `/c/Users/USUARIO/VSCodeProjects/barberia-web/.claude/agents/verificador-contrato.md`.

   A los subagentes generales pásales esa ruta y diles que lean el archivo y sigan sus instrucciones.
7. **Correcciones.** Si hay bloqueantes, devuélvelos al implementador que corresponda y repite la
   revisión. Máximo **2 vueltas**. Si siguen los bloqueantes, pregunta al usuario cómo seguir.
8. **Backlog.** En `docs/backlog.md` de ambos repos:
   - marca `[x]` los criterios cumplidos y probados;
   - pon el estado: **Hecho** si todo está cumplido; **En curso** si queda algo, anotando qué falta y por qué.
9. **Commits**: uno por repo que haya cambiado, con el mensaje `F1-05: <resumen corto>` y al final la
   línea `Co-Authored-By: Claude <noreply@anthropic.com>`. Sin push.
10. Escribe al usuario **dos líneas**: qué quedó y qué sigue. Continúa con la siguiente historia sin
    esperar, salvo que se cumpla una condición de parada.

## Condiciones de parada
- **Terminó la fase o el pedido**: muestra un resumen (historias hechas, en curso y bloqueadas;
  pruebas; pendientes del usuario) y pide permiso para hacer push de los dos repos.
- **Una prueba falla y no se arregla en 2 vueltas**, o un revisor marca un problema de seguridad
  **Crítico** o **Alto** sin resolver.
- **El usuario lo pide.**

## Reglas
- Nunca inventes decisiones de negocio: el backlog y el usuario son la fuente.
- Nunca hagas push sin permiso, ni `git reset --hard`, `push --force` o borrados de historial.
- No cambies migraciones ya subidas: los implementadores crean migraciones nuevas.
- Mantén tus mensajes cortos: el detalle está en los informes y en los commits.
