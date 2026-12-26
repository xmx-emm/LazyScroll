# Project agent instructions

- For source or architecture changes, read `PROJECT_CONTEXT.md` before reading or searching source code. For focused read-only or documentation-only work, read only the relevant files and use the context when it affects scope. Verify important claims against the current files.
- Keep `PROJECT_CONTEXT.md` concise and refresh it whenever code, structure, build behavior, dependencies, verification commands, or durable project knowledge changes.
- Treat `PROJECT_CONTEXT.md` as a navigation aid; current source code and build output remain authoritative.
- Keep source-level checks, emulator/device checks, and external-system operations as separate authorization layers. Do not run device or external-system tests unless the user authorizes that specific scope.
- Preserve the accessibility input pipeline and fail-closed behavior outside supported short-video apps. Prefer focused scanner/router changes over broad architectural rewrites.
- Before committing, refresh `PROJECT_CONTEXT.md`; after committing, compare it with `HEAD` and report whether it remains current.
