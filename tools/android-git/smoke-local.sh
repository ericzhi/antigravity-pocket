#!/system/bin/sh
# Execute with an absolute git path and a fresh disposable app-private directory.
set -eu
umask 077
if [ "$#" -ne 2 ]; then
    echo 'usage: /system/bin/sh smoke-local.sh /absolute/path/to/git /absolute/path/to/fresh-dir' >&2
    exit 2
fi
case "$1" in /*) ;; *) exit 2;; esac
case "$2" in /*) ;; *) exit 2;; esac
test -x "$1"
git=$1
mkdir "$2"
cd "$2"
mkdir home template repo
HOME="$PWD/home"; export HOME
GIT_CONFIG_NOSYSTEM=1; export GIT_CONFIG_NOSYSTEM
GIT_CONFIG_GLOBAL=/dev/null; export GIT_CONFIG_GLOBAL
GIT_TEMPLATE_DIR="$PWD/template"; export GIT_TEMPLATE_DIR
GIT_ALLOW_PROTOCOL=file; export GIT_ALLOW_PROTOCOL
GIT_TERMINAL_PROMPT=0; export GIT_TERMINAL_PROMPT
GIT_PAGER=cat; export GIT_PAGER

"$git" --version
cd repo
"$git" init -b main
"$git" config --local user.name 'Pocket fixture'
"$git" config --local user.email 'fixture@example.invalid'
printf 'before\n' > example.txt
"$git" add -- example.txt
"$git" commit -m 'Initial local smoke fixture'
printf 'after\n' > example.txt
"$git" status --porcelain=v1 | grep -F ' M example.txt'
"$git" --no-pager diff -- example.txt | grep -F '+after'
"$git" show HEAD:example.txt | grep -Fx before
"$git" log -1 --format=%s | grep -Fx 'Initial local smoke fixture'
echo 'PASS: local init/config/add/commit/status/diff/show/log'
