#!/bin/sh
# Regenerates the live demo of the docs site from the bookshop model in docs/demo/: it puts both models in canonical form and writes
# docs/public/demo/bookshop.html, the viewer page that the site embeds, with the Change tab from base to head. It also writes the rules
# page's variant, docs/demo/violation/, the head with a rule that only orders calls outside systems, which shipping's call to the carrier
# breaks, and its page, docs/public/demo/bookshop-violation.html. The track changes page's variant,
# docs/demo/proposal/, is the head with a planned notifications service that consumes order-placed, and its page,
# docs/public/demo/bookshop-proposal.html, has the Change tab from the head to it. It writes docs/public/view/index.html, the viewer the site hosts for the links of `--link`: the demo page
# with its data taken out. Last, it writes the map of each real system the Examples page links to, docs/public/examples/<name>.html, from
# the model in docs/examples/<name>/, which it leaves as the agent wrote it.
# Run it from anywhere, with the wiremap on the PATH built from this checkout, after changing the model or the viewer.
#
#   scripts/docs-demo.sh
set -eu

cd "$(dirname "$0")/.."
wiremap fmt --root docs/demo/base
wiremap fmt --root docs/demo/head
mkdir -p docs/public/demo
wiremap view --base docs/demo/base --root docs/demo/head --out docs/public/demo/bookshop.html --no-open

mkdir -p docs/demo/violation/wiremap
if grep -q '^rule no call to any external' docs/demo/head/wiremap/model.txt; then
  echo "docs-demo.sh: the head already has a rule on externals, which the rules page adds" >&2
  exit 1
fi
{
  cat docs/demo/head/wiremap/model.txt
  echo 'rule no call to any external except from orders'
} > docs/demo/violation/wiremap/model.txt
cp docs/demo/head/wiremap/evidence.txt docs/demo/violation/wiremap/evidence.txt
wiremap fmt --root docs/demo/violation
wiremap view --base docs/demo/base --root docs/demo/violation --out docs/public/demo/bookshop-violation.html --no-open

mkdir -p docs/demo/proposal/wiremap
{
  cat docs/demo/head/wiremap/model.txt
  printf 'service notifications planned {\n  consume order-placed planned\n}\n'
} > docs/demo/proposal/wiremap/model.txt
cp docs/demo/head/wiremap/evidence.txt docs/demo/proposal/wiremap/evidence.txt
wiremap fmt --root docs/demo/proposal
wiremap view --base docs/demo/head --root docs/demo/proposal --out docs/public/demo/bookshop-proposal.html --no-open

if [ "$(grep -c '^const EMBEDDED = ' docs/public/demo/bookshop.html)" != 1 ]; then
  echo "docs-demo.sh: the demo page doesn't hold its data on one line" >&2
  exit 1
fi
mkdir -p docs/public/view
sed 's|^const EMBEDDED = .*;$|const EMBEDDED = /*__DATA__*/null;|' docs/public/demo/bookshop.html > docs/public/view/index.html

mkdir -p docs/public/examples
for dir in docs/examples/*/; do
  name=$(basename "$dir")
  wiremap view --root "docs/examples/$name" --out "docs/public/examples/$name.html" --no-open
done
