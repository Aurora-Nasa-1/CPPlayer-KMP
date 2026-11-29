#!/usr/bin/env bash
# 用 XFS reflink 建 worktree，并把主工作区的增量缓存零拷贝搬过去。
#
# 为什么要这个：同一项目两个版本并行编译时，各自冷启动要重编一遍；
# `build/` 与 `.kotlin/` 占了绝大部分增量状态，reflink 让新 worktree 秒级
# 拿到旧缓存且**不额外占磁盘**（同一 XFS 上共享 extent，写时复制）。
#
# 用法：
#   scripts/worktree-clone.sh <新目录名>            基于当前 HEAD 建新分支
#   scripts/worktree-clone.sh <新目录名> <分支/提交>  基于指定引用
set -euo pipefail

if [ $# -lt 1 ]; then
    echo "用法: $0 <新目录名> [分支或提交]" >&2
    exit 2
fi

name=$1
base=${2:-}
root=$(git rev-parse --show-toplevel)
dest="$(dirname "$root")/$name"

if [ -e "$dest" ]; then
    echo "目标已存在: $dest" >&2
    exit 1
fi

fstype=$(findmnt -no FSTYPE --target "$root" 2>/dev/null || echo unknown)
if [ "$fstype" != "xfs" ]; then
    echo "警告: $root 位于 $fstype，reflink 需要同一 XFS；将退化为普通复制" >&2
fi

if [ -n "$base" ]; then
    git -C "$root" worktree add "$dest" "$base"
else
    git -C "$root" worktree add -b "$name" "$dest"
fi

cloned=0
saved=0
while IFS= read -r -d '' d; do
    rel=${d#"$root"/}
    mkdir -p "$dest/$(dirname "$rel")"
    size=$(du -sm "$d" 2>/dev/null | cut -f1 || echo 0)
    if cp -a --reflink=always "$d" "$dest/$rel" 2>/dev/null; then
        cloned=$((cloned + 1))
        saved=$((saved + size))
    else
        echo "reflink 失败，退回普通复制: $rel" >&2
        rm -rf "${dest:?}/$rel"
        cp -a "$d" "$dest/$rel"
    fi
done < <(find "$root" -maxdepth 3 -type d \( -name build -o -name .kotlin \) \
            -not -path "*/.git/*" -print0)

echo "worktree: $dest"
echo "reflink 克隆 $cloned 个缓存目录，逻辑体积 ${saved} MiB（实际额外占用 ≈ 0）"
