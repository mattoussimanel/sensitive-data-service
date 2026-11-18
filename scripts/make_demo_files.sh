#!/usr/bin/env bash
# Prepares the folder demo-files/ with every document of the demonstration (see docs/demo.md):
# the 14 fictitious documents of the test set plus three error cases. Nothing here is real data.
set -euo pipefail
cd "$(dirname "$0")/.."

mkdir -p demo-files
cp src/test/resources/testset/*.pdf src/test/resources/testset/*.csv src/test/resources/testset/*.docx \
   src/test/resources/testset/*.txt demo-files/

: > demo-files/12-empty.txt                                   # an empty file
printf 'this is not a spreadsheet' > demo-files/13-unsupported.xlsx   # a format the service does not read
head -c 3000 /dev/urandom > demo-files/14-corrupted.pdf       # random bytes with a .pdf name

echo "demo-files/ ready:"
ls -1 demo-files
