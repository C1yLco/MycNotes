#!/usr/bin/env bash
set -euo pipefail

run_sync_write() {
    local operation=$1 output status
    shift
    if output=$("$@" 2>&1); then
        printf '%s\n' "$output"
    else
        status=$?
        printf '%s\n' "$output" >&2
        if [[ "$output" =~ (not\ permitted\ to\ create\ or\ approve\ pull\ requests|Resource\ not\ accessible\ by\ integration|HTTP\ 403|write\ access\ to\ repository\ not\ granted|requested\ URL\ returned\ error:\ 403|GH006:|GH013:|refusing\ to\ allow\ a\ GitHub\ App\ to\ create\ or\ update\ workflow) ]]; then
            echo "::notice::$operation was blocked by GitHub permissions or repository policy. Sync branch: $branch. See docs/upstream-sync.md for manual recovery." >&2
            exit 0
        fi
        return "$status"
    fi
}

git fetch --no-tags https://github.com/Crustack/NotallyX.git refs/heads/main
upstream=$(git rev-parse FETCH_HEAD)
base=$(git rev-parse origin/main)
if git merge-base --is-ancestor "$upstream" "$base"; then
    echo 'main already contains the upstream tip.'
    exit 0
fi

pr=$(gh pr list --repo "$GITHUB_REPOSITORY" --base main --state open --limit 100 \
    --json number,headRefName,isDraft,isCrossRepository \
    --jq 'map(select(.isCrossRepository == false and (.headRefName | startswith("upstream-sync/")))) | first // empty')
number=''
if [[ -n "$pr" ]]; then
    number=$(jq -r '.number' <<< "$pr")
    branch=$(jq -r '.headRefName' <<< "$pr")
else
    branch="upstream-sync/$upstream"
fi
git check-ref-format "refs/heads/$branch"
[[ "$branch" == upstream-sync/* ]]

git config user.name 'github-actions[bot]'
git config user.email '41898282+github-actions[bot]@users.noreply.github.com'
git config rerere.enabled false

start=$base
if [[ -n "$(git ls-remote --heads origin "refs/heads/$branch")" ]]; then
    git fetch --no-tags origin "refs/heads/$branch"
    start=$(git rev-parse FETCH_HEAD)
fi
git switch --detach "$start"

body=$(mktemp)
checklist=$(mktemp)
trap 'rm -f "$body" "$checklist"' EXIT
git show "$base:.github/PULL_REQUEST_TEMPLATE/upstream-sync.md" > "$checklist"

report='.upstream-sync-review.md'
reason=''
paths=''
merge_commit() {
    if git merge --no-ff --no-edit "$1"; then
        return
    fi
    paths=$(git -c core.quotePath=false diff --name-only --diff-filter=U)
    if [[ -z "$paths" ]]; then
        echo 'Merge failed without unmerged files. See the Git error above.' >&2
        exit 1
    fi
    reason="合并 $2 时发生冲突"
    git merge --abort
}

merge_commit "$base" 'MycNotes/main'
if [[ -z "$reason" ]]; then
    merge_commit "$upstream" 'Crustack/NotallyX main'
fi
if [[ -z "$reason" ]]; then
    paths=$(git -c core.quotePath=false diff --name-only "$base" HEAD -- .github/workflows)
    if [[ -n "$paths" ]]; then
        reason='上游更新涉及 GitHub Actions 工作流，需要维护者审核并推送'
    fi
fi

{
    printf '上游提交 [`%s`](https://github.com/Crustack/NotallyX/commit/%s)。\n\n' "$upstream" "$upstream"
    printf '本仓库基准提交 `%s`。\n\n' "$base"
    if [[ -n "$reason" ]]; then
        printf '## 需要人工处理\n\n%s。当前分支可能只包含上次同步结果或审查说明。\n\n' "$reason"
        printf '涉及文件\n\n'
        printf '%s\n' "$paths" | sed 's/^/    /'
        printf '\n请按 [上游同步文档](https://github.com/C1yLco/MycNotes/blob/main/docs/upstream-sync.md) 处理后再送审。\n\n'
    else
        printf '已将上述上游提交合并到同步分支，等待人工审查。\n\n'
    fi
    cat "$checklist"
} > "$body"

if [[ -n "$reason" ]]; then
    git switch --detach "$start"
    if [[ -n "$number" && $(jq -r '.isDraft' <<< "$pr") == false ]]; then
        run_sync_write 'Converting the pull request to a draft' \
            gh pr ready "$number" --repo "$GITHUB_REPOSITORY" --undo
    fi
    if git merge-base --is-ancestor "$start" "$base"; then
        cp "$body" "$report"
        git add -- "$report"
        git commit -m 'Record upstream sync review details'
    fi
elif git ls-files --error-unmatch -- "$report" >/dev/null 2>&1; then
    git rm -- "$report"
    git commit -m 'Remove upstream sync review report'
fi

run_sync_write 'Pushing the sync branch' git push origin "HEAD:refs/heads/$branch"

if [[ -n "$number" ]]; then
    run_sync_write 'Updating the pull request' \
        gh api --method PATCH "repos/$GITHUB_REPOSITORY/pulls/$number" -F "body=@$body" >/dev/null
else
    draft=()
    if [[ -n "$reason" ]]; then
        draft+=(--draft)
    fi
    run_sync_write 'Creating the pull request' \
        gh pr create --repo "$GITHUB_REPOSITORY" --base main --head "$branch" \
            --title '同步 NotallyX 上游更新' --body-file "$body" "${draft[@]}"
fi

run_sync_write 'Creating the sync label' \
    gh label create upstream-sync --repo "$GITHUB_REPOSITORY" --force \
        --color 0366d6 --description 'Upstream synchronization'
run_sync_write 'Labeling the pull request' \
    gh pr edit "${number:-$branch}" --repo "$GITHUB_REPOSITORY" --add-label upstream-sync
