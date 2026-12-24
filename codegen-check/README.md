Schemas `scripts/check-generated-code.sh` generates from, to prove that code from
`metaphor schema generate:kotlin` still builds against this app. They are not a feature of the app,
and no generated file is committed. When a schema shape breaks the generator or the app, add it
here.

- `records`: tables with every field type, in full (client, cache, sync, forms, screens, tests).
- `answers`: nested shapes a service composes, as types only.
