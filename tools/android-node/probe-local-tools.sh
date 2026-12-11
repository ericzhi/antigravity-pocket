#!/system/bin/sh
# Run from Pocket's real terminal in an empty disposable workspace, not adb shell.
# No installation, credentials, remote writes, or execution of downloaded packages.
set -eu
[ "$#" -le 1 ] || { printf '%s\n' 'usage: sh probe-local-tools.sh [--network]' >&2; exit 2; }
network=false
case ${1:-} in
  '') ;;
  --network) network=true ;;
  *) exit 2 ;;
esac
root=$(mktemp -d "./pocket-toolchain-probe.XXXXXX")
cd "$root"
scratch=$(pwd -P)
mkdir home cache
export HOME="$scratch/home"
export GIT_CONFIG_NOSYSTEM=1 npm_config_userconfig="$HOME/.npmrc" npm_config_globalconfig="$HOME/npm-globalrc"
export npm_config_script_shell=/system/bin/sh npm_config_cache="$scratch/cache" npm_config_prefix="$HOME/npm"
export npm_config_registry=https://registry.npmjs.org/ npm_config_update_notifier=false npm_config_ignore_scripts=true
node -v
node -e 'if(process.platform!=="android"||process.arch!=="arm64")throw Error(process.platform+"/"+process.arch); require("fs").writeFileSync("node-proof","pocket");'
[ "$(cat node-proof)" = pocket ]
npm --version
npx --version
# Locally authored zero-dependency executable, never fetched from the registry.
mkdir -p node_modules/.bin
cat > node_modules/.bin/pocket-local-check <<'END'
#!/system/bin/sh
exec node -p "'POCKET_NPX_LOCAL_OK'"
END
chmod 0700 node_modules/.bin/pocket-local-check
[ "$(npx --offline --no pocket-local-check)" = POCKET_NPX_LOCAL_OK ]
if "$network"; then
  npm ping --fetch-retries=0 --fetch-timeout=15000
  node -e 'const r=require("node:https").get("https://registry.npmjs.org/-/ping", x=>{x.resume();if(x.statusCode!==200)process.exitCode=1});r.setTimeout(15000,()=>r.destroy(Error("TLS probe timeout")));r.on("error",e=>{console.error(e.message);process.exitCode=1});'
fi
if command -v git >/dev/null 2>&1; then
  git --version
  git init -q .
  git add node-proof
  git diff --cached --exit-code --quiet && { echo 'Git did not stage node-proof' >&2; exit 1; }
  git -c user.name='Pocket QA' -c user.email=qa@example.invalid -c core.hooksPath=/dev/null -c commit.gpgsign=false commit -qm 'Pocket local toolchain probe'
  [ "$(git log -1 --format=%s)" = 'Pocket local toolchain probe' ]
  git branch --list
  if "$network"; then
    GIT_TERMINAL_PROMPT=0 git -c credential.helper= -c http.sslVerify=true ls-remote https://github.com/octocat/Hello-World.git HEAD
  fi
else
  printf '%s\n' 'SKIP: Git not installed; Node results do not imply Git support.'
fi
printf 'Test artifacts kept at %s\n' "$scratch"
