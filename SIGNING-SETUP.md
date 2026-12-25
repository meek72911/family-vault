# Family Vault durable Android signing — owner-only setup (not yet executed)

## Why this is necessary
The recovered original Family Vault Blood Pilot v0.4 APK uses package
local.family.vault.bloodpilot and signer SHA256
d674544710180a26778803a2a31df5bc0d9f1252122fe4eb50b8f01f2c215f87.
The original private signing key is not in recovered source/archives. A new
key cannot sign a compatible update for that package. If the original key is
found, compare its cert SHA256 exactly and use the existing original
package build guard; do not replace the key or uninstall the app.

If original signer cannot be recovered, the proposed one-time new separate
package is local.family.vault.bloodnext ("Family Vault Next (Preview)").
Keep old app and encrypted data. Verify synthetic backup/restore on device
before migrating real records. All future Next releases keep this exact
package ID and the same permanently retained signer; do not create a
new key for every version.

## Secure owner-controlled setup on Windows or trusted local Codex shell
1. Install/verify official JDK keytool and GitHub CLI. In a private local
   terminal run gh auth login and verify your account has admin rights on
   meek72911/family-vault. Never copy the key or passphrase into chat.
2. Choose an owner-controlled recovery passphrase and save it in a trusted
   password manager separate from the source repository.
3. Create **one** AES/password-protected PKCS12 signer on your local computer,
   outside any source repo. Retain an encrypted offline backup of the
   PKCS12 file in at least two owner-controlled locations. Do not place
   plaintext key or password in GitHub, commits, Library, command history,
   build logs, or app assets. Use keytool -genkeypair with RSA3072/PKCS12,
   alias family-vault-next, strong passphrase, and long validity. Keytool
   can prompt interactively; do not use plaintext -storepass argument.
4. Check its public certificate SHA256 with keytool -list -v; only this
   fingerprint is safe to record in public release notes and CI metadata.
5. For GitHub Actions signing (optional owner-authorized setup), store the
   PKCS12 bytes as Base64 in repository Actions secret
   FAMILY_VAULT_NEXT_KEYSTORE_B64 and the passphrase in a separate Actions
   secret FAMILY_VAULT_NEXT_STOREPASS, only on exact owner repository
   meek72911/family-vault. Use authenticated local gh secret set via
   stdin or the GitHub Actions Secrets page entered directly by the owner.
   Never print either value or use --body secret in shell arguments.
   Base64 is NOT encryption; the GitHub secret manager protects it.
   Store the public expected cert SHA256 as a nonsecret repo variable
   FAMILY_VAULT_NEXT_CERT_SHA256. Keep local encrypted PKCS12 + owner
   password as recovery because secret values cannot be read back from
   GitHub and access may be lost.
6. Confirm the secret **names** exist using gh secret list (no values).
   No plaintext fingerprint or secret values in logs beyond public cert
   digest. Do not allow PR/fork workflows access to signer. Signing jobs
   should be manual, restricted to a trusted reviewed commit/tag, and
   use ephemeral temp files with restricted permissions. A reviewer checks
   apk signature, package name, one signer and expected digest before release.
   No automatic GitHub release or app upgrade until owner approves.
7. Use app/build.sh with SIGN_UPDATE=1, external SIGN_KEYSTORE and
   SIGN_STOREPASS_FILE, and SIGN_EXPECTED_CERT_SHA256. Script verifies
   expected one signer before emitting signed APK. This preview source
   never auto-generates a signer.

## Command examples (owner executes locally)
PowerShell can supply encrypted keystore Base64 to gh secret set without
echoing the string; ensure the file path is the encrypted PKCS12 selected by
the owner and outside the Git checkout:
  [Convert]::ToBase64String([IO.File]::ReadAllBytes($keystore)) |
      gh secret set FAMILY_VAULT_NEXT_KEYSTORE_B64 --repo meek72911/family-vault

For the passphrase, read it using a masked prompt, convert only in memory,
pipe to gh stdin instead of passing as argument, then clear variables;
perform the operation only through an authenticated owner terminal:
  $pw = Read-Host "Next signing passphrase" -AsSecureString
  $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($pw)
  try {
      $plain = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
      $plain | gh secret set FAMILY_VAULT_NEXT_STOREPASS --repo meek72911/family-vault
  } finally {
      [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
      Remove-Variable plain,pw,bstr -ErrorAction SilentlyContinue
  }

Ensure terminal isn't recording sensitive memory, do not use Set-PSDebug,
Start-Transcript, shell traces, or paste actual secret into chat. Owner should
store passphrase independently in password manager. If this setup cannot be
verified securely, stop at unsigned source verification; do not use disposable
signers or publish an APK which cannot receive durable same-package updates.

No signing secret was generated, uploaded, committed, or inspected as part
of this assistant work. This guide is a plan, not completed setup.
