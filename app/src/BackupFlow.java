package local.family.vault;

import android.content.*;
import android.net.Uri;
import android.os.SystemClock;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** Manual provider-selected backup/restore. Never advertises a connected Drive account. */
final class BackupFlow {
    static final int EXPORT_REQUEST=6301, RESTORE_REQUEST=6302;
    private final Main m;
    private int picker=0, picked=0;
    private Uri uri;
    private File prepared;
    private BackupTransfer transfer;
    private EditText password,confirmation;
    private volatile char[] pendingSecret;
    BackupFlow(Main main){m=main;}
    boolean pending(){return picker!=0;}
    void show(){
        if(m.vault==null||!m.session.valid(SystemClock.elapsedRealtime()))return;
        m.page("Backup & recovery",m::home);
        m.note("Optional manual encrypted backup. Select Google Drive in Android Files if available. The selected archive stays encrypted. Restore requires an empty vault; never clear existing data to test recovery.");
        m.note("Use a strong recovery passphrase (ideally six random words). Keep it safely outside this phone. Without it the backup cannot be recovered.");
        if(m.people!=null&&!m.people.isEmpty())m.button("Save encrypted backup",true,this::exportPassword);
        else m.note("Add a profile before creating a backup.");
        if(m.people!=null&&m.people.isEmpty())m.button("Restore encrypted backup",false,this::pickRestore);
        else m.note("Restore is available only in an empty vault. Existing documents will never be replaced.");
        m.note("Automatic Google Drive sync is not enabled. Keep your existing data; a provider readback is not proof of cloud sync or successful device restore.");
        m.button("Back",false,m::home);
    }
    private void exportPassword(){
        if(!m.allowOpenAction())return;
        m.page("Recovery passphrase",this::cancelForm);m.protectSecretCapture();
        m.note("Create a unique strong recovery passphrase. It will protect all profiles and documents in this backup. Do not lose it.");
        password=field("Recovery passphrase");confirmation=field("Confirm passphrase");
        m.button("Encrypt backup",true,()->{
            char[] pass=chars(password),again=chars(confirmation);
            if(pass.length<12||pass.length>256||!Arrays.equals(pass,again)){
                password.setError("Passphrases must match and be 12–256 characters.");
                Arrays.fill(pass,'\0');Arrays.fill(again,'\0');return;
            }
            Arrays.fill(again,'\0');clearFields();prepare(pass);
        });
        m.button("Cancel",false,this::cancelForm);
    }
    private EditText field(String hint){
        EditText e=new EditText(m);e.setHint(hint);
        e.setSingleLine();e.setSaveEnabled(false);e.setTextColor(Main.INK);e.setHintTextColor(Main.MUTED);
        e.setBackground(m.shape(Main.CARD,14,Main.BORDER));e.setPadding(m.dp(16),m.dp(12),m.dp(16),m.dp(12));e.setMinHeight(m.dp(54));
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});
        m.body.addView(e);return e;
    }
    private static char[] chars(EditText field){
        Editable editable=field.getText();char[] v=new char[editable.length()];editable.getChars(0,editable.length(),v,0);return v;
    }
    void clearFields(){
        if(password!=null)password.getText().clear();
        if(confirmation!=null)confirmation.getText().clear();
        password=null;confirmation=null;
    }
    private void cancelForm(){reset();show();}
    private void prepare(char[] pass){
        pendingSecret=pass;
        Vault vault=m.vault;
        CommitToken token=m.operation=new CommitToken(false,SystemClock::elapsedRealtime,m.session.deadline());
        m.work("Encrypting backup",()->{
            File file=null;boolean handed=false;
            try {
                file=File.createTempFile("fvb-", ".tmp",m.getCacheDir());
                PortableBackup.exportFile(vault,file,pass,token);
                final File result=file;
                handed=true;
                return new Main.Result(()->{
                    prepared=result;
                    createPicker();
                },()->result.delete());
            }finally{Arrays.fill(pass,'\0');if(pendingSecret==pass)pendingSecret=null;if(!handed&&file!=null)file.delete();}
        },()->failure("Backup could not be encrypted. Nothing was sent."));
    }
    private void createPicker(){
        if(!m.allowOpenAction()){reset();return;}
        String date=new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.ROOT).format(new Date());
        Intent choose=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"FamilyVault-backup-"+date+".fvb")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        picker=EXPORT_REQUEST;
        try{m.startActivityForResult(choose,picker);}
        catch(RuntimeException unavailable){reset();failure("No writable document provider available.");}
    }
    private void pickRestore(){
        if(!m.allowOpenAction()||m.people==null||!m.people.isEmpty())return;
        Intent choose=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        picker=RESTORE_REQUEST;
        try{m.startActivityForResult(choose,picker);}
        catch(RuntimeException unavailable){reset();failure("No readable document provider available.");}
    }
    boolean result(int request,int result,Intent data){
        if(request!=EXPORT_REQUEST&&request!=RESTORE_REQUEST)return false;
        if(request!=picker)return true; // ignored after lock or activity recreation
        picker=0;
        Uri chosen=data==null?null:data.getData();
        int flag=request==EXPORT_REQUEST?Intent.FLAG_GRANT_WRITE_URI_PERMISSION:Intent.FLAG_GRANT_READ_URI_PERMISSION;
        if(result!=Main.RESULT_OK||!Main.validUri(chosen)||m.checkUriPermission(chosen,android.os.Process.myPid(),android.os.Process.myUid(),flag)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            reset();return true;
        }
        uri=chosen;picked=request;
        if(m.resumed&&!m.stopped){
            m.resumeSession();
            if(m.vault!=null&&!m.busy&&m.session.valid(SystemClock.elapsedRealtime()))m.home();
        }
        return true;
    }
    boolean onHome(){
        if(picked==0||m.vault==null||!m.session.valid(SystemClock.elapsedRealtime()))return false;
        int request=picked;picked=0;
        if(request==EXPORT_REQUEST&&prepared!=null){sendArchive();return true;}
        if(request==RESTORE_REQUEST){restorePassword();return true;}
        reset();return false;
    }
    private void sendArchive(){
        final Uri selected=uri;uri=null;
        final File file=prepared;prepared=null;
        CommitToken token=m.operation=new CommitToken(false,SystemClock::elapsedRealtime,m.session.deadline());
        final BackupTransfer copy=transfer=new BackupTransfer(token,m.session.deadline());
        m.work("Saving and verifying encrypted backup",()->{
            try{
                if(m.checkUriPermission(selected,android.os.Process.myPid(),android.os.Process.myUid(),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                    throw new IOException("Provider did not grant readback access");
                copy.to(m.getContentResolver(),selected,file);
                file.delete();
                return new Main.Result(()->{
                    transfer=null;m.page("Backup verified",this::show);
                    m.note("Encrypted file was written and read back byte-for-byte from your selected provider.");
                    m.note("This does not prove cloud synchronization or recovery on a new device. Never clear app data to test a backup.");
                    m.note("Remember the recovery passphrase; the app cannot recover it for you.");
                    m.button("Done",true,this::show);
                });
            }catch(IOException|RuntimeException failure){
                // Preserve the same encrypted private archive for retry only while this session
                // still owns it. Stale/canceled/locked Result discards the temporary archive.
                return new Main.Result(()->{
                    transfer=null;prepared=file;m.page("Backup not verified",this::cancelForm);
                    m.note("The provider did not return the same complete encrypted file. Do not rely on this copy. Your vault was not changed.");
                    m.button("Choose another location",true,this::createPicker);
                    m.button("Cancel",false,this::cancelForm);
                },()->file.delete());
            }catch(Error failure){file.delete();throw failure;}
        },()->failure("Backup could not be verified. Do not rely on any incomplete file."),Main.IMPORT_IO);
    }
    private void restorePassword(){
        m.page("Unlock backup",this::cancelForm);m.protectSecretCapture();
        m.note("Enter the recovery passphrase from the selected encrypted archive. Restore is only possible into an empty vault.");
        password=field("Recovery passphrase");
        m.button("Verify & restore",true,()->{
            char[] pass=chars(password);
            if(pass.length<12){password.setError("Enter your recovery passphrase.");Arrays.fill(pass,'\0');return;}
            clearFields();restore(pass);
        });
        m.button("Cancel",false,this::cancelForm);
    }
    private void restore(char[] pass){
        pendingSecret=pass;
        final Uri selected=uri;uri=null;
        final Vault vault=m.vault;
        CommitToken token=m.operation=new CommitToken(false,SystemClock::elapsedRealtime,m.session.deadline());
        final BackupTransfer copy=transfer=new BackupTransfer(token,m.session.deadline());
        m.work("Checking encrypted backup",()->{
            File file=null;
            try{
                file=File.createTempFile("fvb-", ".tmp",m.getCacheDir());
                copy.from(m.getContentResolver(),selected,file);
                PortableBackup.Stats stats=PortableBackup.restoreFile(vault,file,pass,token,bytes->{
                    Preview p=new Preview(bytes,0);p.bitmap.recycle();
                });
                return new Main.Result(()->{
                    transfer=null;
                    m.pickerFeedback="Restored "+stats.profiles+" profiles and "+stats.documents+" documents.";
                    m.openSession();
                });
            }catch(java.security.GeneralSecurityException e){throw new IOException("Wrong passphrase or damaged backup");}
            finally{Arrays.fill(pass,'\0');if(pendingSecret==pass)pendingSecret=null;if(file!=null)file.delete();}
        },()->failure("Restore not completed. Check passphrase, archive integrity, or available space. Existing documents were not replaced."),Main.IMPORT_IO);
    }
    private void failure(String message){
        reset();m.page("Backup / recovery",this::show);m.note(message);m.button("Back",true,this::show);
    }
    void cancelTransfer(){char[] secret=pendingSecret;pendingSecret=null;if(secret!=null)Arrays.fill(secret,'\0');BackupTransfer t=transfer;transfer=null;if(t!=null)t.cancel();}
    void reset(){cancelTransfer();clearFields();uri=null;picker=0;picked=0;File f=prepared;prepared=null;if(f!=null)f.delete();}
}
