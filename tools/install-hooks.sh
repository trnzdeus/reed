#!/bin/bash
# Installs Reed's git hooks in this clone (once per clone; the night run checks it is there). Safe to run again.
#   pre-commit: tools/guard-files.sh --staged (the copyright guard)
cd "$(dirname "$0")/.." || exit 1
hook=.git/hooks/pre-commit
mkdir -p .git/hooks
cat > "$hook" <<'H'
#!/bin/bash
exec "$(git rev-parse --show-toplevel)/tools/guard-files.sh" --staged
H
chmod +x "$hook"
echo "Installed $hook (copyright guard)."
