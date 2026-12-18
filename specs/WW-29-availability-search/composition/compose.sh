#!/usr/bin/env bash
# Builds the isolated tree in which WW-29 can be compiled and tested while WW-13/22/23/24/33/86/91 are not on main.
# It clones into an empty directory, never touches a branch of this repository and pushes nothing.
#   compose.sh <empty target directory> [WW-29 revision, default HEAD]
set -euo pipefail
target=${1:?usage: compose.sh <empty target directory> [revision]}
repo=$(git -C "$(dirname "${BASH_SOURCE[0]}")" rev-parse --show-toplevel)
here=$repo/specs/WW-29-availability-search/composition
revision=$(git -C "$repo" rev-parse "${2:-HEAD}")

# Pinned heads of the open pull requests (full ids, so that the result does not move with the branches).
main=$(git -C "$repo" rev-parse 63b6ada)
relocation=$(git -C "$repo" rev-parse a797945)   # WW-33 (#117), contains WW-13 (#116), WW-91 (#114), base (#121)
usage=$(git -C "$repo" rev-parse 00954d9)        # WW-24 (#115)
accounts=$(git -C "$repo" rev-parse 7fdcc89)     # WW-86 account admin, contains WW-22 (#110), WW-23 (#111), #120

[ ! -e "$target" ] || [ -z "$(ls -A "$target")" ] || { echo "compose: $target is not empty"; exit 1; }
git clone -q --shared --no-checkout "$repo" "$target"
cd "$target"
git config user.name compose
git config user.email compose@localhost
git checkout -q --detach "$relocation"
git merge -q --no-edit "$usage"
git merge -q --no-edit "$accounts"

# Everything WW-29 (with its WW-30 dependency) adds to main, as one change.
delta=$(git commit-tree "$revision^{tree}" -p "$main" -m "WW-29 $revision over main")
if ! git cherry-pick "$delta" >/dev/null 2>&1; then
  cucumber=app/backend/src/test/java/pt/ua/workwheels/acceptance/CucumberSpringConfiguration.java
  for file in $(git diff --name-only --diff-filter=U); do
    case $file in
      app/frontend/src/pages/Areas.tsx | app/frontend/src/api.ts) ;;
      "$cucumber") git checkout -q --ours -- "$cucumber" ;; # the scenario clock is added again by the patch below
      *) echo "compose: unexpected conflict: $file"; exit 1 ;;
    esac
  done
  # Both sides only add imports; the dependency heads already import the rest.
  python3 - <<'PY'
import re
path = "app/frontend/src/pages/Areas.tsx"
ours = 'import { Bookings, type BookingPrefill } from "./Bookings";\nimport { Availability } from "./Availability";\n'
text = open(path).read()
text, n = re.subn(r"<<<<<<< [^\n]*\n(.*?)=======\n.*?>>>>>>> [^\n]*\n", lambda m: m.group(1) + ours, text, flags=re.S)
assert n == 1, f"expected one conflict, found {n}"
open(path, "w").write(text)

# WW-30 adds `alternatives` to the same error class to which WW-91 adds `problem`; our side has both.
path = "app/frontend/src/api.ts"
text = open(path).read()
text, n = re.subn(r"<<<<<<< [^\n]*\n.*?=======\n(.*?)>>>>>>> [^\n]*\n", lambda m: m.group(1), text, flags=re.S)
assert n == 2, f"expected two conflicts, found {n}"
open(path, "w").write(text)
PY
  git add -A
  git -c core.editor=true cherry-pick --continue >/dev/null
fi
# Tests of other stories that assume there is no booking table yet: V22 is counted, "has no bookings" looks at the rows,
# and the fake booking port of AccountConcurrencyIT wins over the real one. No assertion is removed.
git apply --index "$here/dependency-test-adaptations.patch"
git commit -q -m "Adapt dependency tests to the booking module"
echo "composed $revision at $(git rev-parse HEAD) (tree $(git rev-parse 'HEAD^{tree}'))"
