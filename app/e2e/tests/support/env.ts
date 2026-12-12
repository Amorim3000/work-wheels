import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';

// Secrets come from the environment or from the git-ignored app/.env created by `make setup`; nothing is hard-coded.
function dotenv(): Record<string, string> {
  try {
    const out: Record<string, string> = {};
    for (const line of readFileSync(process.env.E2E_ENV_FILE ?? resolve(__dirname, '../../../.env'), 'utf8').split('\n')) {
      const m = line.match(/^([A-Z0-9_]+)=(.*)$/);
      if (m) out[m[1]] = m[2].replace(/^'(.*)'$/, '$1');
    }
    return out;
  } catch { return {}; }
}
const file = dotenv();
const get = (key: string, fallback?: string) => process.env[key] ?? file[key] ?? fallback;
const need = (key: string) => { const v = get(key); if (!v) throw new Error(`${key} missing: run "make setup" or export it`); return v; };

export const env = {
  baseUrl: get('E2E_BASE_URL', `http://localhost:${get('FRONTEND_HOST_PORT', '3000')}`)!,
  mailpit: get('MAILPIT_URL', `http://localhost:${get('MAILPIT_UI_PORT', '8025')}`)!,
  authentik: get('AUTHENTIK_ADMIN_URL', `http://localhost:${get('AUTHENTIK_HTTP_PORT', '9000')}`)!,
  get password() { return need('WW_DEMO_PASSWORD'); },
  get akToken() { return need('WW_BACKEND_AK_TOKEN'); },
  get oidcSecret() { return need('WW_OIDC_CLIENT_SECRET'); },
  composeFile: get('COMPOSE_FILE_PATH', resolve(__dirname, '../../../compose.yml'))!,
  // The isolated E2E stack has its own Compose project and env file (make e2e); empty means the default development stack.
  composeProject: process.env.COMPOSE_PROJECT_NAME,
  envFile: process.env.E2E_ENV_FILE,
};

export const PERSONAS = {
  FLEET_MANAGER: { username: 'ines.duarte', name: 'Inês Duarte', area: '/app/fleet', org: 'Work Wheels' },
  CLIENT_MANAGER: { username: 'rui.tavares', name: 'Rui Tavares', area: '/app/client', org: 'Hospital da Ria' },
  EMPLOYEE: { username: 'marta.oliveira', name: 'Marta Oliveira', area: '/app/employee', org: 'Hospital da Ria' },
  TECHNICIAN: { username: 'carlos.mendes', name: 'Carlos Mendes', area: '/app/technician', org: 'Work Wheels' },
  ADMIN: { username: 'platform.admin', name: 'Platform Administrator', area: '/app/admin', org: undefined },
} as const;
export type RoleName = keyof typeof PERSONAS;
/** WW-86 / #108: a synthetic Fleet Manager who is also administrator (both areas). */
export const FLEET_MANAGER_ADMIN = { username: 'ops.admin', name: 'Operations Administrator', areas: ['/app/fleet', '/app/admin'] } as const;
