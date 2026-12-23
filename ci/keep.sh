#!/bin/bash
# keep.sh <branch-suffix> <file-or-folder>: stores CI output on a throwaway branch
set -e
d=$(mktemp -d); cp -r "$2" "$d/"; cd "$d"; git init -q -b "ci-$1"
git -c user.name=ci -c user.email=ci@users.noreply.github.com add -A
git -c user.name=ci -c user.email=ci@users.noreply.github.com commit -qm "run $GITHUB_RUN_NUMBER"
git push -qf "https://x-access-token:$GH_TOKEN@github.com/$GITHUB_REPOSITORY.git" "ci-$1"
