#!/usr/bin/env bash
# Turns the checkout in the current directory into Voilà Speech: replaces the app name in all tracked files and paths.
# "Volla Speech" becomes "Voilà Speech", identifiers (packages, classes, crates, files, secrets, the GitHub repository)
# get the ASCII form "Voila". "Volla" on its own is the phone's brand ("Volla Phone") and stays.
#
# Also left alone:
# - names of things both apps share: the release key and the Claude cloud environment
# - changelog links to versions from before the fork, which exist only in the Volla Speech repository
# - text between <!-- keep-names --> and <!-- /keep-names -->
set -euo pipefail

main() {
  cd "$(git rev-parse --show-toplevel)"
  # the sync runs only in the Volla Speech repository
  git rm -rq --cached scripts/voila .github/workflows/voila.yml
  rm -rf scripts/voila .github/workflows/voila.yml

  git grep -Ilzi volla | xargs -0 perl -0777 -pi -e '
    my @kept;
    s{(<!--\ keep-names\ -->.*?<!--\ /keep-names\ -->
      | AlphaMiro9/volla-speech/(?:releases/tag|compare)/v0\.[123]\.0
      | CN=Volla\ Speech
      | (?:Alias|Umgebung)\ `volla-speech`
      | (?<![A-Za-z0-9_])Volla(?![A-Za-z0-9_-]|\ Speech)
    )}{push @kept, $1; "\0$#kept\0"}gsex;
    s/(?<![A-Za-z0-9_])Volla(?= Speech)/Voil\xc3\xa0/g;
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
