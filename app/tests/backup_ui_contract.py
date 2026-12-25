"""Source routing/guard checks, NOT Android runtime."""
from pathlib import Path
r=Path(__file__).resolve().parents[1]
flow=(r/'src/BackupFlow.java').read_text()
transfer=(r/'src/BackupTransfer.java').read_text()
main=(r/'src/Main.java').read_text()
preview=(r/'src/Preview.java').read_text()
sign=(r/'build.sh').read_text()
checks=[
 ('ACTION_CREATE_DOCUMENT' in flow and 'FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION' in flow),
 ('copy.to(m.getContentResolver(),selected,file);' in flow and flow.index('copy.to(m.getContentResolver(),selected,file);') < flow.index('m.page("Backup verified"')),
 ('Provider did not grant readback access' in flow),
 ('openFileDescriptor(uri,"wt",signal)' in transfer and transfer.index('openFileDescriptor(uri,"wt",signal)') < transfer.rindex('openFileDescriptor(uri,"r",signal)')),
 ('written.requireSame(observed)' in transfer and 'ArchiveCopy.stream(in,null,token)' in transfer),
 ('prepared=file;m.page("Backup not verified"' in flow and 'Choose another location' in flow and '},()->file.delete());' in flow),
 ('Never clear app data to test a backup' in flow),
 ('Preview unavailable' in main and 'The saved file was not changed' in main),
 ('index>=pages' in preview and 'if(index!=0)' in preview),
 ('token.requireActive();v.save' in main),
 ('Original signing keystore required' in sign and 'Wrong update signer: refusing release' in sign and 'keytool -genkeypair' not in sign),
 ('FamilyVaultBloodPilot-UNSIGNED.apk' in sign),
]
for j,c in enumerate(checks): assert c,j
print(f'{len(checks)} backup/preview/signer routing structural checks passed (not Android runtime)')
