# 上游更新与安全检查

MycNotes 每周一北京时间 10:23 检查 [Crustack/NotallyX 的 main 分支](https://github.com/Crustack/NotallyX/tree/main)。也可以在 GitHub 的 **Actions → Upstream sync → Run workflow** 中选择 `main` 手动运行。工作流和脚本需要先进入 MycNotes 的 `main`，并在仓库设置中启用 Actions。

## 同步和审查

1. 如果本仓库的 `main` 已包含当前上游提交，本轮直接结束。否则，工作流更新已有的同仓库同步 PR，或建立 `upstream-sync/<UTC 日期>-<运行编号>` 分支并向 `main` 创建带 `upstream-sync` 标签的 PR。更新分支使用 Git 合并和普通推送。工作流只推送同步分支，最终合并由维护者执行。
2. 在 **Settings → Actions → General → Workflow permissions** 启用 **Allow GitHub Actions to create and approve pull requests**，让内置的 `GITHUB_TOKEN` 能创建 PR。同步流程仅使用该选项的创建能力。若 PR 页面显示 **Approve workflows to run**，在查看上游改动后，由具有写权限的维护者批准运行。Android CI 会执行 `assembleDebug testDebugUnitTest`。合并前在 Checks 中查看构建、单元测试和依赖审查结果。
3. 按 PR 正文清单审查界面、GPL-3.0 原文、原作者署名及数据兼容性。最终合入 `main` 时使用 **Create a merge commit**，保留上游提交历史。若使用压缩合并或变基合并，后续同步可能再次提议已经处理过的提交。

## 处理草稿

自动合并冲突时，草稿正文会列出冲突文件及本次尝试使用的两端提交。若合并结果涉及 `.github/workflows/`，也会转入草稿，交由维护者审核。内置令牌可能无法推送带工作流改动的提交。全新的草稿分支包含临时说明文件 `.upstream-sync-review.md`，已有同步 PR 会保留之前可推送的提交。

在 PR 的同步分支上依次合入 MycNotes 的最新 `main` 和正文所列的上游提交，解决冲突，审核工作流改动，并在提交前移除临时说明文件（如有）。审核时尤其留意上游是否带入发布、部署或额外权限。将结果普通推送到原同步分支，再运行 **Upstream sync** 刷新正文，并将草稿标为可审查。如果已人工处理工作流改动且需保留这些改动，请直接在 PR 中更新审查说明，待检查完成后人工合并。遇到令牌、分支保护或其他 Git 错误，在 Actions 的运行日志中查看具体原因。

## 依赖更新与漏洞检查

Dependabot 每周检查 Gradle 和 GitHub Actions 的版本更新。维护者可在仓库的 **Settings → Advanced Security** 确认已启用 Dependency graph、Dependabot alerts 和 Dependabot security updates。安全更新由 GitHub 根据漏洞告警触发，与每周版本更新分开。

公开仓库可使用免费的 GitHub Dependency Review。它在 PR 上检查 GitHub 依赖图能识别的新增依赖和已知漏洞。Gradle 的解析结果和传递依赖覆盖取决于依赖图已有的数据，此配置没有额外提交 Gradle 依赖图，检查通过仍需人工核对重要依赖变化。
