#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
ROOT=$PWD
mkdir -p host/classes host/work
if command -v javac >/dev/null; then compiler=javac; else compiler="java -m jdk.compiler/com.sun.tools.javac.Main"; fi
$compiler -d host/classes app/src/{BloodIndex,Bounded,CommitToken,SessionWindow,VaultStore,PortableBackup,DocumentSummary,FolderListing,LaunchUnlock,ArchiveCopy}.java app/tests/*.java
for test in Checks CommitChecks SessionChecks StoreChecks SummaryChecks FolderRepairChecks BackupChecks; do
 java -Djava.library.path="$ROOT/host" -cp host/classes local.family.vault.$test "$ROOT/host/work"
done
java -Djava.library.path="$ROOT/host" -cp host/classes local.family.vault.DurableBackupChecks "$ROOT/host/work" "$ROOT/samples/Sample-FamilyVault-2pages.pdf" "$ROOT/samples/Sample-FamilyVault-photo.png"
python3 app/tests/layout_regression.py
python3 app/tests/backup_ui_contract.py
