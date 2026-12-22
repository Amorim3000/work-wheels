# Work Wheels developer interface. `make` lists targets.
#   Local development (days-long infrastructure, backend/frontend on the host):  make setup && make infra-up && make dev
#   Everything in Docker:                                                         make setup && make up
# ENV=e2e selects the isolated E2E stack (own Compose project, env file, ports, volumes): make up ENV=e2e, make reset ENV=e2e.
SHELL := bash
.DEFAULT_GOAL := help

ENV ?= dev
# Compose project name. A second copy of the stack (another worktree) needs its own: make setup BASE_PROJECT=ww-foo PORT_OFFSET=10;
# setup remembers both in app/.env, so later commands in that worktree need no arguments.
BASE_PROJECT ?= $(or $(shell sed -n "s/^WW_BASE_PROJECT=//p" app/.env 2>/dev/null | tail -n 1),work-wheels)
ifeq ($(ENV),e2e)
PROJECT  := $(BASE_PROJECT)-e2e
ENV_FILE := app/.env.e2e
else
PROJECT  := $(BASE_PROJECT)
ENV_FILE := app/.env
endif
COMPOSE_FILE := app/compose.yml
# Infrastructure = every service without a profile; `app` adds the containerized backend and frontend.
# The E2E stack adds a stand-in for the payment provider (no real payment call is ever made by a test).
E2E_OVERLAY := $(if $(filter e2e,$(ENV)),-f app/compose.e2e.yml)
DC  := docker compose -p $(PROJECT) -f $(COMPOSE_FILE) $(E2E_OVERLAY) --env-file $(ENV_FILE)
DCA := $(DC) --profile app

# Precedence: environment > env file > default.
envv = $(or $($(1)),$(shell sed -n "s/^$(1)=//p" $(ENV_FILE) 2>/dev/null | tail -n 1 | tr -d "'"),$(2))
BACKEND_PORT   = $(call envv,BACKEND_HOST_PORT,8080)
FRONTEND_PORT  = $(call envv,FRONTEND_HOST_PORT,3000)
AUTHENTIK_PORT = $(call envv,AUTHENTIK_HTTP_PORT,9000)
MAILPIT_PORT   = $(call envv,MAILPIT_UI_PORT,8025)

# Maven: the wrapper when a JDK is installed, else the same JDK image used for the backend build.
MVN_IMAGE := maven:3.9-eclipse-temurin-21
ifneq ($(shell command -v java 2>/dev/null),)
MVN = cd app/backend && ./mvnw -B -ntp
else
# Docker socket mounted for Testcontainers-based integration tests.
MVN = docker run --rm -u $$(id -u):$$(id -g) --group-add $$(stat -c %g /var/run/docker.sock) \
  --network host -v /var/run/docker.sock:/var/run/docker.sock -v $(CURDIR)/app/backend:/w -w /w \
  -v $(CURDIR)/app/monitoring:/monitoring:ro \
  -v $$HOME/.m2:/m2 -e HOME=/tmp $(MVN_IMAGE) mvn -B -Dmaven.repo.local=/m2/repository
endif

# ex.employee is a deactivated account: signing in as it must fail.
DEMO_USERS := ines.duarte rui.tavares marta.oliveira carlos.mendes platform.admin sofia.lima tiago.reis

.PHONY: help setup infra-up infra-down backend frontend dev up down restart ps logs build seed creds test integration check smoke e2e docs docs-build reset frontend-build simulator-test scripts-test monitoring-test format lint verify

help: ## list targets
	@grep -hE '^[a-z0-9-]+:.*## ' $(MAKEFILE_LIST) | sed 's/:.*## /\t/' | column -t -s $$'\t'

# ---- setup ----------------------------------------------------------------------------------------------------------
setup: ## check dependencies, create the env file with random secrets, install frontend packages (idempotent)
	@missing=0; for tool in docker openssl curl node npm; do \
	  command -v $$tool >/dev/null || { echo "setup: missing required tool '$$tool'"; missing=1; }; done; \
	  docker compose version >/dev/null 2>&1 || { echo "setup: missing 'docker compose' (v2)"; missing=1; }; \
	  [ $$missing = 0 ] || exit 1
	@node_major=$$(node -v | sed 's/v\([0-9]*\).*/\1/'); [ "$$node_major" -ge 22 ] || { echo "setup: Node 22+ required (found $$node_major)"; exit 1; }
	@java_major=$$(java -version 2>&1 | sed -n '1s/[^"]*"\([0-9]*\).*/\1/p'); \
	  [ -n "$$java_major" ] && [ "$$java_major" -ge 21 ] || echo "setup: warning, Java 21+ not found: 'make backend' needs it ('make up' and 'make test' work without)"
	@ENV_FILE=$(notdir $(ENV_FILE)) COMPOSE_PROJECT=$(PROJECT) app/scripts/setup-env.sh
	@if [ "$(ENV)" = dev ] && [ ! -d app/frontend/node_modules ]; then (cd app/frontend && npm ci --no-audit --no-fund); fi

# ---- local development: infrastructure in Docker, backend and frontend on the host -----------------------------------
# authentik-ready is a one-shot (exits 0 once the blueprint is applied): `up --wait` would report it as a failure unless
# something depends on it, so the long-running services are waited on first and the one-shot is then run on its own.
infra-up: setup ## start only the infrastructure (databases, Authentik, Mailpit, Mosquitto, simulator) and wait until ready
	$(DC) up -d --wait $$($(DC) config --services | grep -vx authentik-ready)
	$(DC) up --no-deps --exit-code-from authentik-ready --abort-on-container-exit authentik-ready
	@$(MAKE) --no-print-directory urls

infra-down: ## stop the infrastructure, keeping containers and data (infra-up resumes the very same containers)
	$(DCA) stop

backend: ## Spring Boot on the host (Maven wrapper + DevTools; saving a Java file recompiles and restarts)
	@COMPOSE_PROJECT_NAME=$(PROJECT) ENV_FILE=$(abspath $(ENV_FILE)) app/scripts/dev-backend.sh

frontend: ## Vite on the host: hot reload, single public origin proxying the backend and Authentik
	@COMPOSE_PROJECT_NAME=$(PROJECT) ENV_FILE=$(abspath $(ENV_FILE)) app/scripts/dev-frontend.sh

dev: infra-up ## infra-up, then backend and frontend together (Ctrl-C stops both, the infrastructure keeps running)
	$(MAKE) -j2 --no-print-directory backend frontend

urls:
	@echo "App http://localhost:$(FRONTEND_PORT) | API http://localhost:$(BACKEND_PORT) | Authentik http://localhost:$(AUTHENTIK_PORT) | Mailpit http://localhost:$(MAILPIT_PORT)"

# ---- everything in Docker ------------------------------------------------------------------------------------------
up: setup ## build and start the whole stack (infrastructure + containerized backend and frontend), wait until healthy
	$(DCA) up -d --build --wait
	@$(MAKE) --no-print-directory urls

down: ## stop and remove the containers of every service, keeping the data volumes
	$(DCA) down

restart: ## restart one service: make restart S=backend
	@[ -n "$(S)" ] || { echo "usage: make restart S=<service>"; exit 1; }
	$(DCA) restart $(S)

ps: ## container status
	$(DCA) ps -a

logs: ## follow logs; one service with S=backend
	$(DCA) logs -f --tail=100 $(S)

build: setup ## build the container images
	$(DCA) build

seed: ## re-apply the demo memberships: the backend seeds on every start (restarts the container, or tells you to restart make backend)
	@if $(DCA) ps --status running --services 2>/dev/null | grep -qx backend; then $(DCA) restart backend && $(DCA) up -d --wait backend; \
	else echo "The containerized backend is not running. The seed runs at every backend start (WW_SEED_ENABLED=true): restart 'make backend'."; fi

creds: ## print the demo usernames and the local demo password
	@echo "Demo accounts (password from $(ENV_FILE), local only):"; printf '  %s\n' $(DEMO_USERS)
	@printf 'Password: %s\n' "$$(sed -n "s/^WW_DEMO_PASSWORD=//p" $(ENV_FILE) | tr -d "'")"

# reset only ever touches this worktree's own Compose project (-p), and refuses names that look like a deployment.
reset: ## DESTROY the selected environment's containers and volumes (ENV=dev|e2e); FORCE=1 skips the prompt
	@case "$(PROJECT)" in *deploy*|*stage*|*staging*|*demo*|*prod*) echo "reset: refusing project $(PROJECT): not a local development project"; exit 1;; esac
	@if [ "$(FORCE)" != 1 ]; then \
	  read -r -p "Delete ALL volumes (databases, Authentik state) of project $(PROJECT)? [y/N] " a; \
	  [ "$$a" = y ] || [ "$$a" = Y ] || { echo "aborted"; exit 1; }; fi
	$(DCA) down -v --remove-orphans

# ---- verification (contract C1, see ENGINEERING-INTEGRATION.md) ---------------------------------------------------
# format mutates; lint and every other target only check. verify runs each suite exactly once.
RUFF := ruff@0.17.6
ifneq ($(shell command -v uvx 2>/dev/null),)
RUFF_CMD = uvx $(RUFF)
else
RUFF_CMD = docker run --rm -u $$(id -u):$$(id -g) -v $(CURDIR):/w -w /w ghcr.io/astral-sh/ruff:0.17.6
endif
NPM_FRONTEND = cd app/frontend && { [ -d node_modules ] || npm ci --no-audit --no-fund; }

test: ## backend unit tests (Docker-free)
	$(MVN) test

integration: ## backend integration + Cucumber tests: one `mvn verify`, which also runs the unit tests once (needs Docker)
	$(MVN) verify

frontend-build: ## locked install, tests, typecheck and production build of the frontend
	cd app/frontend && npm ci --no-audit --no-fund && npm test && npm run build

simulator-test: ## telemetry simulator unit tests
	cd app/simulator && python3 -m unittest

monitoring-test: ## promtool: alert rules and the technical-metrics PromQL on deterministic series (needs Docker)
	docker run --rm --entrypoint promtool -v $(CURDIR)/app/monitoring:/m:ro -w /m prom/prometheus:v3.17.0 \
	  check rules alerts.yml
	docker run --rm --entrypoint promtool -v $(CURDIR)/app/monitoring:/m:ro -w /m prom/prometheus:v3.17.0 \
	  test rules alerts.test.yml technical-metrics.test.yml
	python3 -m unittest app/monitoring/test_monitoring_config.py
	app/scripts/monitoring-overlay.test.sh

scripts-test: ## setup-env.sh (Docker stubbed), product-baseline generator and load-evidence (server_p95.py) tests
	app/scripts/setup-env.test.sh
	cd doc/tools && python3 -m unittest -q
	python3 .github/scripts/test_traceability_matrix.py
	cd app/load && python3 -m unittest -q

format: ## apply mechanical formatting: Java (Spotless), TypeScript (Prettier), Python (Ruff); never changes behaviour
	$(MVN) spotless:apply
	$(NPM_FRONTEND) && npm run format
	$(RUFF_CMD) check --fix-only --quiet && $(RUFF_CMD) format --quiet

lint: ## check formatting and static rules without modifying anything (Spotless, Prettier + tsc, Ruff)
	$(MVN) spotless:check
	$(NPM_FRONTEND) && npm run lint
	$(RUFF_CMD) check && $(RUFF_CMD) format --check

verify: lint integration frontend-build simulator-test scripts-test monitoring-test docs-build ## lint + one backend verify (unit + integration) + frontend + simulator + scripts + promtool + strict docs

check: verify ## alias of verify

# SMOKE_URL: absolute base URL of the frontend to probe. Local mode (default) probes the local stack of ENV and may default it;
# SMOKE_MODE=release refuses to run without an explicit SMOKE_URL. app/deploy/smoke.sh (deployment-specific) takes over when present.
smoke: ## non-destructive smoke: make smoke [SMOKE_URL=https://host] [SMOKE_MODE=release]
	@if [ "$(SMOKE_MODE)" = release ] && [ -z "$(SMOKE_URL)" ]; then echo "smoke: release mode requires SMOKE_URL=<absolute URL>"; exit 1; fi
	@if [ -n "$(SMOKE_URL)" ] && ! printf '%s' "$(SMOKE_URL)" | grep -Eq '^https?://[^/ ]+'; then echo "smoke: SMOKE_URL must be an absolute http(s) URL"; exit 1; fi
	@if [ -n "$(SMOKE_URL)" ] && [ -x app/deploy/smoke.sh ]; then exec app/deploy/smoke.sh "$(SMOKE_URL)"; fi
	@base="$(or $(SMOKE_URL),http://localhost:$(FRONTEND_PORT))"; base="$${base%/}"; fail=0; \
	  urls="$$base/ $$base/api/v1/status $$base/application/o/work-wheels/.well-known/openid-configuration"; \
	  if [ -z "$(SMOKE_URL)" ]; then urls="$$urls http://localhost:$(BACKEND_PORT)/api/v1/status http://localhost:$(AUTHENTIK_PORT)/-/health/ready/ http://localhost:$(MAILPIT_PORT)/readyz"; fi; \
	  for u in $$urls; do \
	  if curl -fsS -o /dev/null --max-time 10 "$$u"; then echo "ok    $$u"; else echo "FAIL  $$u"; fail=1; fi; done; exit $$fail

# Playwright runs against its own stack (project $(BASE_PROJECT)-e2e, own secrets, ports 3100/9100/..., own volumes): the
# development environment is never touched. The stack is removed afterwards; KEEP=1 leaves it up for diagnosis
# (clean with `make reset ENV=e2e`). REPEAT=2 runs the suite twice. On an OS Playwright does not know (Ubuntu 26.04) the
# Ubuntu 24.04 build is selected automatically.
e2e: ## isolated Playwright run (own stack, started and removed automatically); KEEP=1 keeps it, REPEAT=n repeats
	@$(MAKE) --no-print-directory setup ENV=e2e
	@trap 'if [ "$(KEEP)" = 1 ]; then echo "e2e: stack kept (make ps ENV=e2e, make reset ENV=e2e)"; else $(MAKE) -C $(CURDIR) --no-print-directory reset ENV=e2e FORCE=1; fi' EXIT; \
	  WW_SYNTHETIC_DATA_ENABLED=true $(MAKE) --no-print-directory up ENV=e2e && \
	  cd app/e2e && { [ -f package-lock.json ] && npm ci --no-audit --no-fund || npm install; } && \
	  { [ -n "$$PLAYWRIGHT_HOST_PLATFORM_OVERRIDE" ] || ! grep -q '^VERSION_ID="26.04"' /etc/os-release || export PLAYWRIGHT_HOST_PLATFORM_OVERRIDE=ubuntu24.04-x64; } && \
	  npx playwright install chromium && \
	  for i in $$(seq 1 $${REPEAT:-1}); do \
	    echo "e2e: run $$i"; \
	    E2E_ENV_FILE=$(abspath app/.env.e2e) COMPOSE_PROJECT_NAME=$(BASE_PROJECT)-e2e npx playwright test || exit 1; \
	  done

# ---- documentation --------------------------------------------------------------------------------------------------
docs: ## serve MkDocs with live reload on http://localhost:8000
	python3 .github/scripts/traceability-matrix.py
ifneq ($(shell command -v mkdocs >/dev/null 2>&1 && python3 -c 'import material' 2>/dev/null && echo y),)
	mkdocs serve -f doc/mkdocs.yml
else
	docker run --rm -p 8000:8000 -u $$(id -u):$$(id -g) -e HOME=/tmp -e PIP_USER=1 -e PATH=/tmp/.local/bin:/usr/local/bin:/usr/bin:/bin \
	  -v $(CURDIR):/w -w /w python:3.12-slim sh -c 'pip install -q -r doc/requirements.txt && mkdocs serve -f doc/mkdocs.yml -a 0.0.0.0:8000'
endif

docs-build: ## strict MkDocs build (local mkdocs-material, else Docker)
	python3 .github/scripts/traceability-matrix.py
ifneq ($(shell command -v mkdocs >/dev/null 2>&1 && python3 -c 'import material' 2>/dev/null && echo y),)
	mkdocs build -f doc/mkdocs.yml --strict
else
	docker run --rm -u $$(id -u):$$(id -g) -e HOME=/tmp -e PIP_USER=1 -e PATH=/tmp/.local/bin:/usr/local/bin:/usr/bin:/bin \
	  -v $(CURDIR):/w -w /w python:3.12-slim sh -c 'pip install -q -r doc/requirements.txt && mkdocs build -f doc/mkdocs.yml --strict'
endif
