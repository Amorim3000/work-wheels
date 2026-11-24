# Work Wheels developer interface. `make` lists targets; quick start: make setup && make up
SHELL := bash
.DEFAULT_GOAL := help

COMPOSE_FILE := app/compose.yml
ENV_FILE     := app/.env
# Fixed project name (set in compose.yml): every command touches only this stack's containers and volumes.
DC := docker compose -f $(COMPOSE_FILE) --env-file $(ENV_FILE)

# Precedence: environment > app/.env > default.
envv = $(or $($(1)),$(shell sed -n "s/^$(1)=//p" $(ENV_FILE) 2>/dev/null | tail -n 1 | tr -d "'"),$(2))
BACKEND_PORT   = $(call envv,BACKEND_HOST_PORT,8080)
FRONTEND_PORT  = $(call envv,FRONTEND_HOST_PORT,3000)
AUTHENTIK_PORT = $(call envv,AUTHENTIK_HTTP_PORT,9000)
MAILPIT_PORT   = $(call envv,MAILPIT_UI_PORT,8025)

# Maven: local if installed, else the same JDK image used for the backend build.
MVN_IMAGE := maven:3.9-eclipse-temurin-21
ifneq ($(shell command -v mvn 2>/dev/null),)
MVN = cd app/backend && mvn -B
else
# Docker socket mounted for Testcontainers-based integration tests.
MVN = docker run --rm -u $$(id -u):$$(id -g) --group-add $$(stat -c %g /var/run/docker.sock) \
  --network host -v /var/run/docker.sock:/var/run/docker.sock -v $(CURDIR)/app/backend:/w -w /w \
  -v $$HOME/.m2:/m2 -e HOME=/tmp $(MVN_IMAGE) mvn -B -Dmaven.repo.local=/m2/repository
endif

DEMO_USERS := ines.duarte rui.tavares marta.oliveira carlos.mendes platform.admin sofia.lima tiago.reis

.PHONY: help setup up down restart dev build logs ps seed reset test integration e2e check smoke docs creds frontend-build

help: ## list targets
	@grep -hE '^[a-z-]+:.*## ' $(MAKEFILE_LIST) | sed 's/:.*## /\t/' | column -t -s $$'\t'

setup: ## create app/.env with random secrets (idempotent, never overwrites)
	@app/scripts/setup-env.sh

up: setup ## build and start the whole stack, wait until healthy
	$(DC) up -d --build --wait

down: setup ## stop the stack (keeps volumes)
	$(DC) down

restart: down up ## down, then up

dev: up ## start the stack and follow backend/frontend logs (the OIDC origin is fixed, so there is no host dev server; rebuild one service with `make up`)
	$(DC) logs -f --tail=20 backend frontend

build: setup ## build the container images
	$(DC) build

logs: setup ## follow logs; one service with S=backend
	$(DC) logs -f --tail=100 $(S)

ps: setup ## container status
	$(DC) ps

seed: setup ## re-apply the demo organizations and memberships (idempotent; the backend also seeds on every start)
	$(DC) restart backend
	$(DC) up -d --wait backend

reset: setup ## DESTROY this project's containers and volumes (down -v); FORCE=1 skips the prompt
	@if [ "$(FORCE)" != 1 ]; then \
	  read -r -p "Delete ALL work-wheels volumes (databases, Authentik state)? [y/N] " a; \
	  [ "$$a" = y ] || [ "$$a" = Y ] || { echo "aborted"; exit 1; }; fi
	$(DC) down -v --remove-orphans

test: ## backend unit tests
	$(MVN) test

integration: ## backend unit + integration tests (mvn verify)
	$(MVN) verify

frontend-build:
	cd app/frontend && npm ci --no-audit --no-fund && npm test && npm run build

# The public origin must be `localhost`: it is the registered OIDC redirect and the token issuer host.
# On an OS Playwright does not support (e.g. Ubuntu 26.04) export PLAYWRIGHT_HOST_PLATFORM_OVERRIDE=ubuntu24.04-x64.
e2e: ## Playwright against the running stack (make up first)
	cd app/e2e && { [ -f package-lock.json ] && npm ci || npm install; } && npx playwright install chromium \
	  && E2E_BASE_URL=http://localhost:$(FRONTEND_PORT) npx playwright test

# verify already runs the unit tests, so `integration` covers both.
check: integration frontend-build docs ## unit + integration + frontend build + strict docs

smoke: ## curl status, frontend, same-origin proxy, OIDC discovery, Authentik and Mailpit
	@fail=0; for u in http://localhost:$(BACKEND_PORT)/api/v1/status http://localhost:$(FRONTEND_PORT)/ \
	  http://localhost:$(FRONTEND_PORT)/api/v1/status \
	  http://localhost:$(FRONTEND_PORT)/application/o/work-wheels/.well-known/openid-configuration \
	  http://localhost:$(AUTHENTIK_PORT)/-/health/ready/ http://localhost:$(MAILPIT_PORT)/readyz; do \
	  if curl -fsS -o /dev/null --max-time 10 "$$u"; then echo "ok    $$u"; else echo "FAIL  $$u"; fail=1; fi; done; exit $$fail

docs: ## strict MkDocs build (local mkdocs-material, else Docker)
ifneq ($(shell command -v mkdocs >/dev/null 2>&1 && python3 -c 'import material' 2>/dev/null && echo y),)
	mkdocs build -f doc/mkdocs.yml --strict
else
	docker run --rm -u $$(id -u):$$(id -g) -e HOME=/tmp -e PIP_USER=1 -e PATH=/tmp/.local/bin:/usr/local/bin:/usr/bin:/bin \
	  -v $(CURDIR):/w -w /w python:3.12-slim sh -c 'pip install -q -r doc/requirements.txt && mkdocs build -f doc/mkdocs.yml --strict'
endif

creds: setup ## print the demo usernames and the local demo password
	@echo "Demo accounts (password from app/.env, local only):"; printf '  %s\n' $(DEMO_USERS)
	@printf 'Password: %s\n' "$$(sed -n "s/^WW_DEMO_PASSWORD=//p" $(ENV_FILE) | tr -d "'")"
