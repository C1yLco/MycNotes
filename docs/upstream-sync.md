# 上游更新与安全检查

MycNotes 每周一北京时间 10:23 检查 [Crustack/NotallyX 的 main 分支](https://github.com/Crustack/NotallyX/tree/main)。也可以在 GitHub 的 **Actions → Upstream sync → Run workflow** 中选择 `main` 手动运行。工作流和脚本需要先进入 MycNotes 的 `main`，并在仓库设置中启用 Actions。

## 同步和审查

1. 如果本仓库的 `main` 已包含当前上游提交，本轮直接结束。否则，工作流更新已有的同仓库同步 PR，或使用 `upstream-sync/<上游提交 SHA>` 分支向 `main` 创建 PR，并尝试添加 `upstream-sync` 标签。同一上游提交重试时会复用分支。工作流只推送同步分支，最终合并由维护者执行。
2. 自动创建 PR 需要仓库允许 Actions 创建 PR。若权限或分支规则阻止操作，运行日志会显示受阻的操作和同步分支名。若分支已推送，维护者可以从该分支手动创建 PR。若推送受阻，维护者可在本地合并上游并用自己的权限推送同步分支。若只有添加标签受阻，可在 PR 页面手动添加。若 PR 页面显示 **Approve workflows to run**，在查看上游改动后，由具有写权限的维护者批准运行。Android CI 会执行 `assembleDebug testDebugUnitTest`。合并前在 Checks 中查看构建、单元测试和依赖审查结果。
3. 按 PR 正文清单审查界面、GPL-3.0 原文、原作者署名及数据兼容性。最终合入 `main` 时使用 **Create a merge commit**，保留上游提交历史。若使用压缩合并或变基合并，后续同步可能再次提议已经处理过的提交。

## 处理草稿

自动合并冲突时，草稿正文会列出冲突文件及本次尝试使用的两端提交。若合并结果涉及 `.github/workflows/`，也会转入草稿，交由维护者审核。内置令牌可能无法推送带工作流改动的提交。全新的草稿分支包含临时说明文件 `.upstream-sync-review.md`，已有同步 PR 会保留之前可推送的提交。

在 PR 的同步分支上依次合入 MycNotes 的最新 `main` 和正文所列的上游提交，解决冲突，审核工作流改动，并在提交前移除临时说明文件（如有）。审核时尤其留意上游是否带入发布、部署或额外权限。将结果普通推送到原同步分支，再运行 **Upstream sync** 刷新正文，并将草稿标为可审查。如果已人工处理工作流改动且需保留这些改动，请直接在 PR 中更新审查说明，待检查完成后人工合并。遇到令牌、分支保护或其他 Git 错误，在 Actions 的运行日志中查看具体原因。

## 更新翻译覆盖率

在 **Actions → Update Translation Coverage in README → Run workflow** 选择 `main`。有变动时，工作流会为 `TRANSLATIONS.md` 开 PR，不直接推送 `main`。同样需要允许 Actions 创建 PR；如 GitHub 提示批准 CI，请先核对内容再批准。若权限拒绝创建，可从日志所列分支手动开 PR。

## 依赖更新与漏洞检查

Dependabot 每周检查 Gradle 和 GitHub Actions 的版本更新。维护者可在仓库的 **Settings → Advanced Security** 确认已启用 Dependency graph、Dependabot alerts 和 Dependabot security updates。安全更新由 GitHub 根据漏洞告警触发，与每周版本更新分开。

GitHub Dependency Review 会尝试检查依赖图识别的新增依赖和已知漏洞。结果仅供参考，发现问题或遇到 API 拒绝访问时均不会阻止 PR。依赖图关闭时，请在审查时手动核对依赖变更。
