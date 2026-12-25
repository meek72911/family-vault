# Family Vault Next 0.5 candidate — private compile proof
Base public MIT commit 1637e036b3fff0adf1643c0d76fa5160ee50d973, exact app
source recovered. New isolated local.family.vault.bloodnext versionCode1,
versionName0.5-preview-next, label Family Vault Next (Preview).
The manifest share authority matches new package; Outlet creates dynamic
authority from Context package, and Main denies both old and new own
authority imports. AndroidKeyStore/app-private isolation belongs to platform;
existing package/storage never touched. No signed update claim.
Same safe encrypted backup/readback/session/synthetic-data behavior.
SDK35/API35 and build-tools35 recovered official repository SHA1 metadata.
Java package classes remain local.family.vault with explicit manifest class
names; application ID and content provider are distinct.
AAPT2/D8/16KiB aligned unsigned ARM64 APK SHA256
50c179df2b6f0acf43eb28f8e2cff6f7eb50eac4921e244a7bbd2860b0a7c393.
Native libs unchanged from original approved source proof:
libvaultblood.so 4c917d7e73e0719305c8e33ea21301a14607b639b113a51f99505ca4a39851ea,
libfamilyindex.so 3b3e6f50f19963e8b883ca1453cc21274b4eb03718932f10816e008adb10122e.
Fresh Java host 681+45 and structural31+16 after new signer/authority contract
checks. Host fallback; no device, Keystore/SAF/profile real migration, signed
APK or release. No actual identity documents, credentials, key material or
user vault included. Durable key setup pending owner action described separately.
