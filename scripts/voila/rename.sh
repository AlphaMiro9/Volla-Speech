#!/usr/bin/env bash
# Turns the checkout in the current directory into Voilà Speech: replaces "Volla" in all tracked files and paths.
# Display text gets "Voilà", identifiers (packages, classes, crates, files) get the ASCII form "Voila".
#
# Left alone:
# - .github/workflows: shared by both apps, and GITHUB_TOKEN may only push workflow files identical to those on main
# - names of things that exist outside the code: the GitHub repository, signing secrets and key, the cloud environment
# - text between <!-- keep-names --> and <!-- /keep-names -->
set -euo pipefail

main() {
  cd "$(git rev-parse --show-toplevel)"
  git rm -rq --cached scripts/voila
  rm -rf scripts/voila

  git grep -Ilzi volla -- . ':!.github/workflows' | xargs -0 perl -0777 -pi -e '
    my @kept;
    s{(<!--\ keep-names\ -->.*?<!--\ /keep-names\ -->
      | AlphaMiro9/volla-speech
      | VOLLA_(?:KEY\w*|\*)
      | CN=Volla\ Speech
      | (?:Alias|Umgebung)\ `volla-speech`
    )}{push @kept, $1; "\0$#kept\0"}gisex;
    s/(?<![A-Za-z0-9_])Volla(?![A-Za-z0-9_-])/Voil\xc3\xa0/g;
    s/Volla/Voila/g; s/volla/voila/g; s/VOLLA/VOILA/g;
    s/\0(\d+)\0/$kept[$1]/g;
  '

  git ls-files -z | while IFS= read -r -d '' path; do
    new=$(sed 's/Volla/Voila/g; s/volla/voila/g' <<<"$path")
    if [ "$new" != "$path" ]; then
      mkdir -p "$(dirname "$new")"
      git mv "$path" "$new"
      rmdir -p --ignore-fail-on-non-empty "$(dirname "$path")" # git mv leaves empty folders behind
    fi
  done
}

main
