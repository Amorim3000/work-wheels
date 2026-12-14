# Local workspace and worktrees

How each member and each AI session lays out a local copy of the repository. One folder per task keeps work, Docker stacks and Spec Kit state from leaking between tasks and between parallel sessions.

## Layout

The parent folder can have any name and live anywhere; only the three folders inside it are fixed.

```text
work-wheels/                 any name; not a git repository
├── main/                    clone of the repository, always on branch main
├── worktrees/
│   ├── WW-123-short-description/     one worktree per task
│   └── review-pr-45/                 one worktree per PR review
└── backup/                  local copies and backups; never inside a checkout
```

- `main/` holds only `main`. Use it to `git fetch`, read the current state and create worktrees; never develop, check out other branches or leave changes there.
- Each task or review gets its own worktree in `worktrees/`, named after its branch (`/` becomes `-`): `WW-123-short-description`, or `review-pr-<number>` for a review.
- `backup/` holds anything that is not a worktree but must be kept: old copies, saved `.env` files, exported evidence. It is outside every checkout, so nothing in it can be committed.

## Create a worktree

New work starts from the latest `origin/main`, not from the local `main` branch:

```bash
git -C main fetch origin
git -C main worktree add --lock --reason "WW-123 <short reason>" \
  ../worktrees/WW-123-short-description -b WW-123-short-description origin/main
```

Review of an existing pull request, without a local branch:

```bash
git -C main fetch origin pull/45/head
git -C main worktree add --detach ../worktrees/review-pr-45 FETCH_HEAD
```

`--lock` stops `git worktree prune` from dropping the worktree while its folder is unavailable; unlock it when the task ends. Start the editor or agent session inside the worktree. Do not use tools that create worktrees inside the checkout (for example Claude Code's `claude -w`, which writes to `main/.claude/worktrees/`).

One session per worktree. A second person or agent on the same task gets a second worktree.

## Isolate Docker and Spec Kit

**Docker.** Every stack is a Compose project. A worktree that runs its own stack needs a unique project name and ports:

```bash
make setup BASE_PROJECT=ww-123 PORT_OFFSET=10
```

The values are stored in that worktree's `app/.env` and reused by every `make` target, so `make up`, `make down` and `make reset` only touch that project; `make e2e` uses `<BASE_PROJECT>-e2e`. Choose a `PORT_OFFSET` not used by another running stack. Only one worktree at a time keeps the default project name `work-wheels`.

**Spec Kit.** The Spec Kit files are local, not tracked: install them in each worktree that needs them, as described in `AGENTS.md` (Spec-driven workflow). Their ignore entries belong in `main/.git/info/exclude`, which all worktrees share. Select the feature per worktree with `SPECIFY_FEATURE_DIRECTORY`.

## Migrate an existing workspace

Moving a working copy into this layout must not lose work or break a running session.

1. Inventory: `git -C <clone> worktree list`, and in each worktree `git status --untracked-files=all`, `git stash list`, its ignored local files (`git status --ignored`: `app/.env`, `app/.env.e2e`, local Spec Kit) and `docker compose ls`. Record the HEAD of each.
2. Leave alone any worktree that an open session, editor or running stack is using. Move it later.
3. Unlock if locked (`git worktree unlock <old>`) and move worktrees with `git worktree move <old> worktrees/<branch-name>`, never with `mv`. Git updates both sides of the link and the folder keeps its untracked and ignored files.
4. Move the main clone last (`mv old-clone main`), then run `git -C main worktree repair` so every worktree finds it again. A worktree still in use can keep working through a temporary symlink from the old path to `main/`; repair it and remove the symlink when its session ends.
5. Move loose copies and backups into `backup/`.
6. Check: each worktree has the same HEAD, branch and status as in step 1, and `git -C main fsck --connectivity-only` reports no errors.

Compose projects are named by `BASE_PROJECT`, not by folder, so moving a worktree keeps its volumes. Stopped containers still show the old path; restart them from the new one.

## Remove old worktrees

A worktree can be removed only when all of these hold:

- `git status --untracked-files=all` is empty and there is no stash entry for its branch;
- its `HEAD` is on the remote (`git branch -r --contains HEAD` is not empty);
- no session, editor or process uses it, and its Docker stack is stopped.

Then save the ignored local files (`git -C worktrees/<name> status --ignored` lists them; `git worktree remove` deletes them), stop the stack and remove the worktree:

```bash
mkdir -p backup/worktree-env/<name>
for f in .env .env.e2e; do [ -f "worktrees/<name>/app/$f" ] && cp -p "worktrees/<name>/app/$f" "backup/worktree-env/<name>/"; done       # .env and .env.e2e hold generated secrets
(cd worktrees/<name> && make down)                                # containers off; volumes stay
git -C main worktree unlock worktrees/<name>                      # if it was locked
git -C main worktree remove worktrees/<name>
```

`git worktree remove` refuses a worktree with changes; never add `--force` to get past that. The branch stays, so the worktree can be recreated. Delete a stack's volumes (`make reset`) only on purpose: it destroys its databases and Authentik state.

## Protect local files

- `app/.env`, `app/.env.e2e` and local Spec Kit files are ignored by git and exist only in that worktree. They contain generated secrets: keep their permissions private (`chmod 600`), never commit or paste them, and copy them to `backup/` before removing the worktree.
- `backup/` is never edited by tasks and never deleted without checking its contents with the owner.
- Never use `git clean -fdx`, `git reset --hard`, `git stash` or `git worktree prune` in a shared workspace without checking what they remove: the stash list and the worktree records are shared by every worktree.
