#!/usr/bin/env bash
# Bidirectional sync between WSL2 native XFS workspace and Windows repo (/mnt/e/project/CPPlayer-KMP).
# Usage:
#   bash scripts/wsl-sync.sh status [--full] [--include-reference]
#   bash scripts/wsl-sync.sh push [--force] [--dry-run] [--skip-ignored] [--include-reference]
#   bash scripts/wsl-sync.sh pull [--force] [--dry-run] [--skip-ignored] [--include-reference]
#   bash scripts/wsl-sync.sh auto [--force] [--dry-run] [--skip-ignored] [--include-reference]
set -euo pipefail

ACTION="status"
ACTION_SET=0
FORCE=0
DRY_RUN=0
SKIP_IGNORED=0
INCLUDE_REF=0
FULL_STATUS=0
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WSL_REPO="$(cd "$SCRIPT_DIR/.." && pwd)"
WIN_REPO="/mnt/e/project/CPPlayer-KMP"

while [ $# -gt 0 ]; do
    case "$1" in
        status|push|pull|auto)
            if [ "$ACTION_SET" -eq 0 ]; then ACTION="$1"; ACTION_SET=1
            else echo "Unexpected extra action: $1" >&2; exit 2; fi
            ;;
        --force|-f) FORCE=1 ;;
        --dry-run|-n) DRY_RUN=1 ;;
        --skip-ignored) SKIP_IGNORED=1 ;;
        --include-reference) INCLUDE_REF=1 ;;
        --full) FULL_STATUS=1 ;;
        --wsl-repo) shift; WSL_REPO="${1:?--wsl-repo requires a path}" ;;
        --win-repo) shift; WIN_REPO="${1:?--win-repo requires a path}" ;;
        -h|--help)
            sed -n '2,8p' "${BASH_SOURCE[0]}"
            exit 0
            ;;
        *) echo "Unknown argument: $1" >&2; exit 2 ;;
    esac
    shift
done

if [ "$WSL_REPO" = "$WIN_REPO" ] || [[ "$WSL_REPO" == /mnt/* ]]; then
    echo "ERROR: Run this script inside the WSL2 native repo (e.g. /home/vos/workspace/CPPlayer-KMP), not $WSL_REPO." >&2
    echo "From Windows, use: pwsh -File scripts/wsl-sync.ps1 $ACTION" >&2
    exit 1
fi
if [ ! -d "$WSL_REPO/.git" ] || [ ! -d "$WIN_REPO/.git" ]; then
    echo "ERROR: Missing git repo (WSL=$WSL_REPO, WIN=$WIN_REPO)." >&2
    exit 1
fi

IGNORE_RE='^(local\.properties|hs_err_pid.*\.log|replay_pid.*\.log|[^/]+\.init\.gradle|build-verify-.*|\.gradle-verify-.*|artifacts/.*)$'

collect_repo_snapshot() {
    local repo="$1"
    local prefix="$2"
    local untracked_mode="$3" # uall | uno

    declare -g "${prefix}_head=$(git -C "$repo" rev-parse HEAD)"
    declare -g "${prefix}_branch=$(git -C "$repo" symbolic-ref --quiet --short HEAD 2>/dev/null || true)"

    declare -gA "${prefix}_dirty=()"
    declare -gA "${prefix}_del=()"
    declare -gA "${prefix}_active=()"
    declare -gA "${prefix}_shared=()"

    local -n _dirty="${prefix}_dirty"
    local -n _del="${prefix}_del"
    local -n _active="${prefix}_active"
    local -n _shared="${prefix}_shared"

    while IFS= read -r -d '' entry; do
        [ -z "$entry" ] && continue
        local xy="${entry:0:2}"
        local p="${entry:3}"
        if [[ "$xy" == R* || "$xy" == C* || "$xy" == ?R || "$xy" == ?C ]]; then
            local orig=""
            IFS= read -r -d '' orig || true
            if [ -n "${orig:-}" ] && ! [[ "$orig" =~ $IGNORE_RE ]]; then
                _active["$orig"]=1
                if [ ! -f "$repo/$orig" ]; then
                    _del["$orig"]=1
                fi
            fi
        fi
        if [[ "$p" =~ $IGNORE_RE ]]; then
            continue
        fi
        _active["$p"]=1
        if [ -f "$repo/$p" ]; then
            _dirty["$p"]=$(sha256sum "$repo/$p" | cut -d' ' -f1)
        elif [ ! -e "$repo/$p" ]; then
            _del["$p"]=1
        fi
    done < <(git -C "$repo" -c core.quotePath=false status --porcelain=v1 -z "-$untracked_mode")

    if [ "$SKIP_IGNORED" -eq 0 ]; then
        for f in "AGENTS.md" "sentry.properties"; do
            if [ -f "$repo/$f" ]; then
                _shared["$f"]=$(sha256sum "$repo/$f" | cut -d' ' -f1)
            fi
        done
        if [ -d "$repo/scripts" ]; then
            while IFS= read -r -d '' f; do
                local rel="${f#"$repo"/}"
                _shared["$rel"]=$(sha256sum "$f" | cut -d' ' -f1)
            done < <(find "$repo/scripts" -maxdepth 1 -type f \( -name '*vip*' -o -name '*license*' -o -name '*keygen*' \) -print0)
        fi
        if [ -d "$repo/.workbuddy" ]; then
            while IFS= read -r -d '' f; do
                local rel="${f#"$repo"/}"
                _shared["$rel"]=$(sha256sum "$f" | cut -d' ' -f1)
            done < <(find "$repo/.workbuddy" -path "$repo/.workbuddy/trash" -prune -o -type f -print0)
        fi
        if [ -d "$repo/.workbuddy-ai" ]; then
            while IFS= read -r -d '' f; do
                local rel="${f#"$repo"/}"
                _shared["$rel"]=$(sha256sum "$f" | cut -d' ' -f1)
            done < <(find "$repo/.workbuddy-ai" -type f -print0)
        fi
        if [ -d "$repo/native" ]; then
            while IFS= read -r -d '' f; do
                local rel="${f#"$repo"/}"
                _shared["$rel"]=$(sha256sum "$f" | cut -d' ' -f1)
            done < <(find "$repo/native" \( -name 'target' -o -name 'target-*' \) -prune -o -type f ! \( -name '*.dll' -o -name '*.so' -o -name '*.dylib' -o -name '*.exe' -o -name '*.pdb' -o -name '*.lib' -o -name '*.a' \) -print0)
        fi
        if [ "$INCLUDE_REF" -eq 1 ] && [ -d "$repo/reference" ]; then
            while IFS= read -r -d '' f; do
                local rel="${f#"$repo"/}"
                _shared["$rel"]=$(sha256sum "$f" | cut -d' ' -f1)
            done < <(find "$repo/reference" \( -name 'build' -o -name '.gradle' -o -name 'target' -o -name 'node_modules' -o -name '.dart_tool' -o -name '.cxx' \) -prune -o -type f -print0)
        fi
    fi
}

declare -A base_dirty=()
declare -A base_del=()
declare -A base_shared=()
base_head=""
base_branch=""
base_synced_at=""
has_baseline=0

load_baseline() {
    local sf="$WSL_REPO/.git/wsl-sync-state.tsv"
    [ -f "$sf" ] || sf="$WIN_REPO/.git/wsl-sync-state.tsv"
    [ -f "$sf" ] || return 0
    has_baseline=1
    while IFS=$'\t' read -r kind c1 c2; do
        case "$kind" in
            SYNCED_AT) base_synced_at="$c1" ;;
            HEAD) base_head="$c1" ;;
            BRANCH) base_branch="$c1" ;;
            DIRTY) [ -n "${c2:-}" ] && base_dirty["$c2"]="$c1" ;;
            DEL) [ -n "${c1:-}" ] && base_del["$c1"]=1 ;;
            SHARED) [ -n "${c2:-}" ] && base_shared["$c2"]="$c1" ;;
        esac
    done < "$sf"
}

save_baseline() {
    local head="$1"
    local branch="$2"
    local -n dirty_ref="$3"
    local -n del_ref="$4"
    local -n shared_ref="$5"
    local tmp
    tmp=$(mktemp /tmp/cpp-state-XXXXXX.tsv)
    {
        printf 'SYNCED_AT\t%s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)"
        printf 'HEAD\t%s\n' "$head"
        printf 'BRANCH\t%s\n' "$branch"
        for k in "${!dirty_ref[@]}"; do
            printf 'DIRTY\t%s\t%s\n' "${dirty_ref[$k]}" "$k"
        done | LC_ALL=C sort
        for k in "${!del_ref[@]}"; do
            printf 'DEL\t%s\n' "$k"
        done | LC_ALL=C sort
        for k in "${!shared_ref[@]}"; do
            printf 'SHARED\t%s\t%s\n' "${shared_ref[$k]}" "$k"
        done | LC_ALL=C sort
    } > "$tmp"
    cp "$tmp" "$WSL_REPO/.git/wsl-sync-state.tsv"
    cp "$tmp" "$WIN_REPO/.git/wsl-sync-state.tsv"
    rm -f "$tmp"
}

val_tag() {
    local p="$1"
    local prefix="$2"
    local -n _vt_dirty="${prefix}_dirty"
    local -n _vt_del="${prefix}_del"
    if [ -n "${_vt_dirty[$p]:-}" ]; then printf 'F:%s' "${_vt_dirty[$p]}"
    elif [ -n "${_vt_del[$p]:-}" ]; then printf 'D'
    else printf 'C'
    fi
}

list_working_changes_vs_base() {
    local prefix="$1"
    local -n cur_dirty="${prefix}_dirty"
    local -n cur_del="${prefix}_del"
    declare -A seen=()
    for k in "${!cur_dirty[@]}" "${!cur_del[@]}" "${!base_dirty[@]}" "${!base_del[@]}"; do
        [ -n "${seen[$k]+x}" ] && continue
        seen["$k"]=1
        local vc vb
        vc=$(val_tag "$k" "$prefix")
        if [ -n "${base_dirty[$k]:-}" ]; then vb="F:${base_dirty[$k]}"
        elif [ -n "${base_del[$k]:-}" ]; then vb="D"
        else vb="C"
        fi
        if [ "$vc" != "$vb" ]; then
            printf '%s\n' "$k"
        fi
    done | LC_ALL=C sort
}

list_shared_changes_vs_base() {
    local prefix="$1"
    local -n cur_shared="${prefix}_shared"
    declare -A seen=()
    for k in "${!cur_shared[@]}" "${!base_shared[@]}"; do
        [ -n "${seen[$k]+x}" ] && continue
        seen["$k"]=1
        if [ "$INCLUDE_REF" -eq 0 ] && [[ "$k" == reference/* ]]; then continue; fi
        local vc="${cur_shared[$k]:-<ABSENT>}"
        local vb="${base_shared[$k]:-<ABSENT>}"
        if [ "$vc" != "$vb" ]; then
            printf '%s\n' "$k"
        fi
    done | LC_ALL=C sort
}

copy_file_to_win() {
    local rel="$1"
    local src="$WSL_REPO/$rel"
    local dst="$WIN_REPO/$rel"
    mkdir -p "$(dirname "$dst")"
    if [[ "$rel" == *.bat || "$rel" == *.cmd ]]; then
        sed 's/\r$//' "$src" | sed 's/$/\r/' > "$dst"
    else
        cp -p "$src" "$dst"
    fi
}

copy_file_to_wsl() {
    local rel="$1"
    local src="$WIN_REPO/$rel"
    local dst="$WSL_REPO/$rel"
    mkdir -p "$(dirname "$dst")"
    if [ "$rel" = "gradlew" ] || [[ "$rel" == *.sh ]]; then
        sed 's/\r$//' "$src" > "$dst"
        chmod 755 "$dst"
    else
        cp -p "$src" "$dst"
        chmod 644 "$dst"
    fi
}

sync_dir_to_dir() {
    local src_repo="$1"
    local dst_repo="$2"
    local src_prefix="$3"
    local dst_prefix="$4"
    local to_win="$5"

    local src_head src_branch dst_head dst_branch
    eval "src_head=\$${src_prefix}_head; src_branch=\$${src_prefix}_branch"
    eval "dst_head=\$${dst_prefix}_head; dst_branch=\$${dst_prefix}_branch"

    local -n src_dirty="${src_prefix}_dirty"
    local -n src_del="${src_prefix}_del"
    local -n src_active="${src_prefix}_active"
    local -n src_shared="${src_prefix}_shared"
    local -n dst_dirty="${dst_prefix}_dirty"
    local -n dst_del="${dst_prefix}_del"
    local -n dst_shared="${dst_prefix}_shared"

    if [ "$FORCE" -eq 0 ]; then
        if [ "$src_head" != "$dst_head" ]; then
            if ! git -C "$src_repo" cat-file -e "$dst_head^{commit}" 2>/dev/null || \
               ! git -C "$src_repo" merge-base --is-ancestor "$dst_head" "$src_head" 2>/dev/null; then
                echo "ABORT: Target ($dst_repo) HEAD ${dst_head:0:8} has commits not in source ($src_repo). Sync the other direction first or pass --force." >&2
                exit 1
            fi
        fi
        local indep=()
        if [ "$has_baseline" -eq 1 ]; then
            while IFS= read -r f; do
                [ -z "$f" ] && continue
                if [ "$(val_tag "$f" "$dst_prefix")" != "$(val_tag "$f" "$src_prefix")" ]; then
                    indep+=("$f")
                fi
            done < <(list_working_changes_vs_base "$dst_prefix")
        else
            for f in "${!dst_dirty[@]}"; do
                if [ -z "${src_dirty[$f]+x}" ]; then indep+=("$f"); fi
            done
        fi
        if [ "${#indep[@]}" -gt 0 ]; then
            echo "ABORT: Target ($dst_repo) has independent uncommitted/untracked changes (${#indep[@]} files, e.g. ${indep[*]:0:10}). Sync other direction first or pass --force." >&2
            exit 1
        fi
        if [ "$SKIP_IGNORED" -eq 0 ] && [ "$has_baseline" -eq 1 ]; then
            declare -A src_sh_chg=()
            while IFS= read -r f; do [ -n "$f" ] && src_sh_chg["$f"]=1; done < <(list_shared_changes_vs_base "$src_prefix")
            local sh_indep=()
            while IFS= read -r f; do
                [ -z "$f" ] && continue
                if [ "${src_shared[$f]:-}" != "${dst_shared[$f]:-}" ]; then
                    sh_indep+=("$f")
                fi
            done < <(list_shared_changes_vs_base "$dst_prefix")
            if [ "${#sh_indep[@]}" -gt 0 ]; then
                echo "ABORT: Target ($dst_repo) modified shared ignored files (${sh_indep[*]:0:10}). Sync other direction first or pass --force." >&2
                exit 1
            fi
        fi
    fi

    if [ "$DRY_RUN" -eq 1 ]; then
        echo "[dry-run] Would sync $src_repo -> $dst_repo (HEAD=${src_head:0:8}, dirty=${#src_dirty[@]}, deleted=${#src_del[@]})."
        return 0
    fi

    local did_reset=0
    if [ "$src_head" != "$dst_head" ]; then
        local bfile
        bfile=$(mktemp /tmp/cpp-sh-bundle-XXXXXX.bundle)
        trap 'rm -f "$bfile"' RETURN
        local mb=""
        if git -C "$src_repo" cat-file -e "$dst_head^{commit}" 2>/dev/null; then
            mb=$(git -C "$src_repo" merge-base "$dst_head" "$src_head" 2>/dev/null || true)
        fi
        if [ -n "$mb" ]; then
            git -C "$src_repo" bundle create "$bfile" "$mb..HEAD" >/dev/null
        else
            git -C "$src_repo" bundle create "$bfile" HEAD >/dev/null
        fi
        git -C "$dst_repo" bundle unbundle "$bfile" >/dev/null
        git -C "$dst_repo" reset -q --hard
        if [ -n "$src_branch" ]; then
            git -C "$dst_repo" checkout -q -B "$src_branch" "$src_head"
        else
            git -C "$dst_repo" checkout -q --detach "$src_head"
        fi
        did_reset=1
    elif [ -n "$src_branch" ] && [ "$src_branch" != "$dst_branch" ]; then
        git -C "$dst_repo" checkout -q -B "$src_branch" "$src_head"
    fi

    local reverted=0 stale=0 deleted=0 updated=0 shared_cnt=0
    while IFS= read -r -d '' entry; do
        [ -z "$entry" ] && continue
        local xy="${entry:0:2}"
        local p="${entry:3}"
        if [[ "$xy" == R* || "$xy" == C* || "$xy" == ?R || "$xy" == ?C ]]; then
            local orig=""
            IFS= read -r -d '' orig || true
            if [ -n "${orig:-}" ] && ! [[ "$orig" =~ $IGNORE_RE ]] && [ -z "${src_active[$orig]+x}" ]; then
                git -C "$dst_repo" checkout -q -- "$orig" 2>/dev/null || true
                reverted=$((reverted + 1))
            fi
        fi
        if [[ "$p" =~ $IGNORE_RE ]]; then continue; fi
        if [ -z "${src_active[$p]+x}" ]; then
            if [ "$xy" = "??" ]; then
                rm -f -- "$dst_repo/$p"
                stale=$((stale + 1))
            else
                git -C "$dst_repo" checkout -q -- "$p"
                reverted=$((reverted + 1))
            fi
        fi
    done < <(git -C "$dst_repo" -c core.quotePath=false status --porcelain=v1 -z -uall)

    for d in "${!src_del[@]}"; do
        if [ -e "$dst_repo/$d" ] || [ -L "$dst_repo/$d" ]; then
            rm -f -- "$dst_repo/$d"
            deleted=$((deleted + 1))
        fi
    done

    for f in "${!src_dirty[@]}"; do
        if [ "$did_reset" -eq 0 ] && [ "${dst_dirty[$f]:-}" = "${src_dirty[$f]}" ]; then
            continue
        fi
        if [ "$to_win" -eq 1 ]; then copy_file_to_win "$f"; else copy_file_to_wsl "$f"; fi
        updated=$((updated + 1))
    done

    if [ "$SKIP_IGNORED" -eq 0 ]; then
        for f in "${!src_shared[@]}"; do
            if [ "${dst_shared[$f]:-}" = "${src_shared[$f]}" ]; then continue; fi
            if [ "$to_win" -eq 1 ]; then copy_file_to_win "$f"; else copy_file_to_wsl "$f"; fi
            shared_cnt=$((shared_cnt + 1))
        done
        if [ "$has_baseline" -eq 1 ]; then
            for f in "${!base_shared[@]}"; do
                if [ "$INCLUDE_REF" -eq 0 ] && [[ "$f" == reference/* ]]; then continue; fi
                if [ -z "${src_shared[$f]+x}" ] && [ -n "${dst_shared[$f]+x}" ]; then
                    rm -f -- "$dst_repo/$f"
                    deleted=$((deleted + 1))
                fi
            done
        fi
    fi

    if [ "$SKIP_IGNORED" -eq 1 ] && [ "$has_baseline" -eq 1 ]; then
        save_baseline "$src_head" "$src_branch" "${src_prefix}_dirty" "${src_prefix}_del" base_shared
    else
        if [ "$INCLUDE_REF" -eq 0 ] && [ "$has_baseline" -eq 1 ]; then
            local -n _src_sh="${src_prefix}_shared"
            for k in "${!base_shared[@]}"; do
                if [[ "$k" == reference/* ]] && [ -z "${_src_sh[$k]+x}" ]; then
                    _src_sh["$k"]="${base_shared[$k]}"
                fi
            done
        fi
        save_baseline "$src_head" "$src_branch" "${src_prefix}_dirty" "${src_prefix}_del" "${src_prefix}_shared"
    fi
    echo "[sync] OK (${src_repo} -> ${dst_repo}): updated=$updated shared=$shared_cnt reverted=$reverted stale=$stale deleted=$deleted"
}

load_baseline
win_scan_mode="uall"
if [ "$ACTION" = "status" ] && [ "$FULL_STATUS" -eq 0 ]; then
    win_scan_mode="uno"
fi

collect_repo_snapshot "$WSL_REPO" "wsl" "uall"
collect_repo_snapshot "$WIN_REPO" "win" "$win_scan_mode"

case "$ACTION" in
    status)
        echo "=== WSL2 <-> Windows Sync Status ==="
        echo "WSL2    : $WSL_REPO  HEAD=${wsl_head:0:8}  branch=${wsl_branch:-(detached)}  dirty=${#wsl_dirty[@]}  del=${#wsl_del[@]}"
        echo "Windows : $WIN_REPO  HEAD=${win_head:0:8}  branch=${win_branch:-(detached)}  dirty=${#win_dirty[@]}  del=${#win_del[@]}  (scan=$win_scan_mode)"
        if [ "$win_scan_mode" = "uno" ]; then
            echo "  (Tip: pass --full to also scan untracked files on /mnt/e Windows side)"
        fi
        if [ "$has_baseline" -eq 1 ]; then
            echo "Baseline: syncedAt=$base_synced_at  head=${base_head:0:8}"
        else
            echo "Baseline: none yet"
        fi
        ;;
    push)
        sync_dir_to_dir "$WSL_REPO" "$WIN_REPO" "wsl" "win" 1
        ;;
    pull)
        sync_dir_to_dir "$WIN_REPO" "$WSL_REPO" "win" "wsl" 0
        ;;
    auto)
        if [ "$has_baseline" -eq 0 ]; then
            echo "ERROR: No sync baseline found for 'auto'. Run 'push' or 'pull' once first." >&2
            exit 1
        fi
        wsl_chg=0; win_chg=0
        [ "$wsl_head" != "$base_head" ] && wsl_chg=1
        [ "$win_head" != "$base_head" ] && win_chg=1
        [ -n "$(list_working_changes_vs_base wsl)" ] && wsl_chg=1
        [ -n "$(list_working_changes_vs_base win)" ] && win_chg=1
        if [ "$SKIP_IGNORED" -eq 0 ]; then
            [ -n "$(list_shared_changes_vs_base wsl)" ] && wsl_chg=1
            [ -n "$(list_shared_changes_vs_base win)" ] && win_chg=1
        fi
        if [ "$wsl_chg" -eq 0 ] && [ "$win_chg" -eq 0 ]; then
            echo "[sync] Already in sync (0 changes on either side)."
        elif [ "$wsl_chg" -eq 1 ] && [ "$win_chg" -eq 0 ]; then
            echo "[auto] WSL2 has new changes -> pushing to Windows..."
            sync_dir_to_dir "$WSL_REPO" "$WIN_REPO" "wsl" "win" 1
        elif [ "$win_chg" -eq 1 ] && [ "$wsl_chg" -eq 0 ]; then
            echo "[auto] Windows has new changes -> pulling to WSL2..."
            sync_dir_to_dir "$WIN_REPO" "$WSL_REPO" "win" "wsl" 0
        else
            echo "CONFLICT: Both WSL2 and Windows changed since last sync ($base_synced_at). Run 'push --force' or 'pull --force'." >&2
            exit 1
        fi
        ;;
esac
