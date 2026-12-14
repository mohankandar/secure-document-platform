# LexaVault UI (`frontend/securedoc-ui`)

The LexaVault screens (the Case File screens): React 18, TypeScript and Vite.

- Build: `npm run build` (type check, then the Vite build).
- Tests that need no running app: `npm run test:standalone` (see `package.json` for each suite).
- Run locally: `.\Start-LexaVault-Local.ps1` from the repository root starts the backend and this app (http://localhost:5173).

The screens live under `src/studio`; the API client is `src/api/client.ts`. The code map for these screens is
`docs/architecture/maps/13a-frontend-cases.md` and `13b-frontend-admin.md`.
