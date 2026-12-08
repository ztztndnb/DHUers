#!/usr/bin/env python3
"""比对「远端 main 的 tree」与「本地 index 的 tree」，判断本地内容是否与远端完全一致。

用法：
    python3 scripts/sync_remote.py            # 只比对，输出 MATCH / MISMATCH
    python3 scripts/sync_remote.py -v         # 打印每个差异项

设计说明
--------
本机访问 github.com 会被限速超时（git fetch/clone 均失败），只有 api.github.com
可用，因此本地仓库无法用正常 fetch 对齐远端历史，只能保证「内容层」一致。
git status 相对本地 HEAD 计算，在 HEAD 是幽灵 commit（远端不存在）时会误报
大量 M/A，不能当作「有没有要推的东西」的判据 —— 本脚本的输出才是。

退出码：0 = 一致；1 = 有差异；2 = 查询失败。
"""
import json
import subprocess
import sys
import urllib.error
import urllib.request

REPO = "Alansmaolt/SchedR"
BRANCH = "main"


def token_from_remote() -> str:
    url = subprocess.run(
        ["git", "remote", "get-url", "origin"],
        capture_output=True, text=True, check=True,
    ).stdout.strip()
    # https://user:TOKEN@github.com/owner/repo.git
    if "@" not in url or "://" not in url:
        sys.exit("remote origin 里没有凭据，无法访问 GitHub API")
    cred = url.split("://", 1)[1].split("@", 1)[0]
    return cred.split(":", 1)[1] if ":" in cred else cred


def api(url: str, token: str):
    req = urllib.request.Request(
        url,
        headers={"Authorization": "token " + token,
                 "Accept": "application/vnd.github+json"},
    )
    return json.load(urllib.request.urlopen(req, timeout=30))


def main() -> int:
    verbose = "-v" in sys.argv
    token = token_from_remote()
    try:
        commit = api("https://api.github.com/repos/%s/commits/%s" % (REPO, BRANCH), token)
        tree_sha = commit["commit"]["tree"]["sha"]
        tree = api("https://api.github.com/repos/%s/git/trees/%s?recursive=1"
                   % (REPO, tree_sha), token)
    except urllib.error.HTTPError as e:
        print("查询失败 HTTP %s: %s" % (e.code, e.read().decode()[:200]))
        return 2

    remote = {e["path"]: (e["mode"], e["sha"]) for e in tree["tree"] if e["type"] == "blob"}
    local = {}
    out = subprocess.run(["git", "ls-files", "-s"], capture_output=True, text=True).stdout
    for line in out.splitlines():
        meta, path = line.split("\t", 1)
        mode, sha, _stage = meta.split()
        local[path] = (mode, sha)

    only_remote = sorted(set(remote) - set(local))
    only_local = sorted(set(local) - set(remote))
    differ = [(p, local[p], remote[p]) for p in sorted(set(remote) & set(local))
              if local[p] != remote[p]]

    wt = subprocess.run(["git", "write-tree"], capture_output=True, text=True).stdout.strip()
    ok = not only_remote and not only_local and not differ

    print("remote main : %s  tree %s  (%d blobs)"
          % (commit["sha"][:12], tree_sha[:12], len(remote)))
    print("local index : tree %s  (%d blobs)" % (wt[:12], len(local)))
    print("only_remote %d / only_local %d / differ %d"
          % (len(only_remote), len(only_local), len(differ)))
    if verbose:
        for p in only_remote:
            print("  +R", p)
        for p in only_local:
            print("  +L", p)
        for p, a, b in differ:
            print("  != %s  local %s %s  remote %s %s" % (p, a[0], a[1][:8], b[0], b[1][:8]))
    print("RESULT: %s" % ("MATCH 本地内容与远端完全一致，无待推内容" if ok else "MISMATCH 有内容差异，需要推送"))
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
