# The pipeline study's records

Raw material of [study-remote-pipeline](../study-remote-pipeline.md). The first file added here other
than this one closed the window in which the pre-registration could be amended.

- `ledger/` — one JSON file per item, sheet and walk, named by its id in lower case. The fields are
  the frozen table's.
- `raw/` — one directory per item that ran a harness, named the same way. Text files end in `.txt`
  or `.jsonl`: this repository's `.gitignore` drops `*.log`, and a raw run that git ignored is a run
  nobody can check.
