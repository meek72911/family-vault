package local.family.vault;

import android.app.*;
import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.biometrics.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class Main extends Activity {
    static final int INK=0xff29241d, GREEN=0xff525f39, MUTED=0xff6e6253, PAPER=0xfff8f0e4, CARD=0xfffcf6ed, BORDER=0xffdfd0b9, SAND=0xffeee0c9;
    static final ExecutorService IO=Executors.newSingleThreadExecutor();
    // A sender may block forever; keep all vault opening/preview work off that queue.
    static final ExecutorService IMPORT_IO=new ThreadPoolExecutor(0,2,30,TimeUnit.SECONDS,
        new SynchronousQueue<Runnable>());
    int credentialSequence=4200, credentialRequest=0;
    static final int PICK_DOCUMENT_REQUEST=6201;
    static final long AUTH_WINDOW_MS=120000L, AUTH_RETURN_MS=15000L;
    static final class Result {
        final Runnable apply,discard;
        Result(Runnable apply){this(apply,()->{});}
        Result(Runnable apply,Runnable discard){this.apply=apply;this.discard=discard;}
    }
    final Handler handler=new Handler(Looper.getMainLooper());
    LinearLayout root, body, navigation;
    ScrollView screen;
    Vault vault;
    Map<String,String> people;
    Uri input;
    String chosen;
    Runnable back;
    int epoch;
    boolean stopped,busy,sharing,resumed;
    boolean pickerPending,pickerOutcome,externalImport,secretCapture;
    int pageGeneration;
    final LaunchUnlock launchUnlock=new LaunchUnlock();
    String pickerFeedback="";
    final SessionWindow session=new SessionWindow();
    final BackupFlow backupFlow=new BackupFlow(this);
    final BroadcastReceiver screenOff=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))lock("Device screen locked. Unlock to continue.");
        }
    };
    CommitToken operation;
    ImportRead providerRead;
    CancellationSignal auth;
    boolean authPending, credentialPending;
    long authReadyAt, authStartedAt;
    Bitmap displayed;
    ImageView displayedImage;
    final Runnable authExpiry=()->{if(authPending||authReadyAt!=0)lock("Authentication timed out.");};
    final Runnable timeout=()->lock("Session ended. Unlock again.");
    int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(PAPER);
        root.setSaveEnabled(false);root.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            android.graphics.Insets ime=insets.getInsets(WindowInsets.Type.ime());
            v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));return insets;
        });
        screen=new ScrollView(this);screen.setBackgroundColor(PAPER);screen.setFillViewport(true);
        screen.setSaveEnabled(false);screen.setVerticalScrollBarEnabled(false);
        screen.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setFocusableInTouchMode(true);
        body.setPadding(dp(20),dp(14),dp(20),dp(28));
        screen.addView(body,new ScrollView.LayoutParams(-1,-2));
        root.addView(screen,new LinearLayout.LayoutParams(-1,0,1));
        navigation=new LinearLayout(this);navigation.setOrientation(LinearLayout.HORIZONTAL);
        navigation.setBackgroundColor(CARD);navigation.setVisibility(View.GONE);
        root.addView(navigation,new LinearLayout.LayoutParams(-1,-2));setContentView(root);
        root.post(()->{WindowInsetsController controller=root.getWindowInsetsController();
            if(controller!=null)controller.setSystemBarsAppearance(
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        });
        if(Build.VERSION.SDK_INT>=33)registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF));
        pickerPending=b!=null&&b.getBoolean("pickerPending",false);
        Intent intent=getIntent();
        try{
            if(Intent.ACTION_SEND.equals(intent.getAction())){
                externalImport=true;
                input=singleUri(intent);
                if(!validUri(input))throw new IOException();
            } else if(!Intent.ACTION_MAIN.equals(intent.getAction())) throw new IOException();
        }catch(Exception invalid){
            input=null; page("Cannot import",this::finish);
            note("Share one PDF or photo with read access."); button("Close",true,this::finish); return;
        }
        launchUnlock.arm(pickerPending);
        lock("");
    }
    public void onStart(){super.onStart(); stopped=false;}
    public void onResume(){
        super.onResume();resumed=true;stopped=false;
        finishAuthIfReady();
        resumeSession();
        applyCapturePolicy();
        root.post(this::maybeLaunchUnlock);
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused&&root!=null)root.post(this::maybeLaunchUnlock);
    }
    void maybeLaunchUnlock(){
        if(launchUnlock.take(resumed,hasWindowFocus(),stopped,authPending||credentialPending||authReadyAt!=0,
            session.active(),vault!=null,pickerPending||backupFlow.pending()))unlock();
    }
    void applyCapturePolicy(){
        boolean protect=LaunchUnlock.protectCapture(secretCapture,resumed,stopped,vault!=null,session.valid(SystemClock.elapsedRealtime()));
        if(protect)getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    void protectSecretCapture(){secretCapture=true;applyCapturePolicy();}
    public void onPause(){resumed=false;applyCapturePolicy();super.onPause();}
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        // Keep only the fact a system document picker is open, not the file, profile or auth state.
        out.putBoolean("pickerPending",pickerPending);
    }
    public void onStop(){
        stopped=true;applyCapturePolicy();backupFlow.clearFields();
        long now=SystemClock.elapsedRealtime();
        if(session.valid(now)){
            session.leave(now,pickerPending||backupFlow.pending());
            // Hide private UI and throw away decrypted previews and profile labels. A still
            // authenticated session may reopen storage on return without another system prompt.
            discardVisibleState();
            if(!sharing)Outlet.stop();
            page("Vault paused",this::finish);
            note("Return to continue before this unlock session expires.");
            scheduleSession();
        }else if(session.active()||vault!=null||busy){
            lock("Unlock to continue.");
        }
        // When the system credential screen covers a locked vault, keep only authPending.
        super.onStop();
    }
    public void onDestroy(){
        stopped=true;launchUnlock.cancel();applyCapturePolicy();abort();backupFlow.reset();session.clear();
        clearAuth();
        unregisterReceiver(screenOff);
        handler.removeCallbacks(timeout);
        releasePreview();vault=null;people=null;
        super.onDestroy();
    }
    public void onBackPressed(){ if(!allowOpenAction())return;if(back!=null) back.run(); else finish(); }
    void releasePreview(){
        if(displayedImage!=null)displayedImage.setImageDrawable(null);
        if(displayed!=null&&!displayed.isRecycled())displayed.recycle();
        displayedImage=null;displayed=null;
    }
    GradientDrawable shape(int color,int radius,int stroke){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));
        if(stroke!=0)g.setStroke(dp(1),stroke);return g;
    }
    android.graphics.drawable.Drawable pressed(int fill,int radius,int stroke){
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x26525f39),shape(fill,radius,stroke),null);
    }
    void click(View v,String label,Runnable action){
        v.setClickable(true);v.setFocusable(true);
        if(label!=null)v.setContentDescription(label);
        v.setOnClickListener(w->{if(!busy&&allowOpenAction())action.run();});
    }
    LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.HORIZONTAL);r.setGravity(Gravity.CENTER_VERTICAL);return r;}
    LinearLayout column(){LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.VERTICAL);return r;}
    LinearLayout.LayoutParams weight(){return new LinearLayout.LayoutParams(0,-2,1);}
    void gap(LinearLayout parent,int size){View space=new View(this);parent.addView(space,new LinearLayout.LayoutParams(1,dp(size)));}
    void append(LinearLayout parent,View child,int margin){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(margin);parent.addView(child,lp);
    }
    TextView label(String value,int size,int color,boolean bold,boolean serif){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);
        t.setTypeface(Typeface.create(serif?"serif":bold?"sans-serif-medium":"sans-serif",bold&&serif?Typeface.BOLD:Typeface.NORMAL));
        t.setLineSpacing(dp(1),1);t.setIncludeFontPadding(true);return t;
    }
    TextView text(String value,int size,int color,boolean bold){
        TextView t=label(value,size,color,bold,false);t.setPadding(0,dp(3),0,dp(3));body.addView(t);return t;
    }
    TextView heading(String value,int size,boolean serif){
        TextView t=label(value,size,INK,true,serif);t.setAccessibilityHeading(true);append(body,t,16);return t;
    }
    void note(String value){text(value,14,MUTED,false);}
    void beginPage(Runnable previous){
        releasePreview();back=previous;
        View focused=getCurrentFocus();
        if(focused instanceof EditText){WindowInsetsController controller=root.getWindowInsetsController();
            if(controller!=null)controller.hide(WindowInsets.Type.ime());focused.clearFocus();
        }
        body.removeAllViews();navigation.removeAllViews();navigation.setVisibility(View.GONE);
        // Drop the prior secret view before changing capture policy.
        secretCapture=false;applyCapturePolicy();
        body.requestFocus();screen.scrollTo(0,0);
        int page=++pageGeneration;
        screen.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener(){
            public void onGlobalLayout(){
                if(screen.getViewTreeObserver().isAlive())screen.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                if(page==pageGeneration)screen.scrollTo(0,0);
            }
        });
    }
    LinearLayout iconAction(String name,String description,Runnable action){
        LinearLayout box=row();box.setGravity(Gravity.CENTER);box.setBackground(pressed(SAND,25,0));box.setMinimumHeight(dp(48));box.setMinimumWidth(dp(48));
        box.addView(new VaultIcon(this,name,INK),new LinearLayout.LayoutParams(dp(23),dp(23)));click(box,description,action);return box;
    }
    void bar(boolean brand,Runnable previous,boolean settings){
        LinearLayout r=row();r.setMinimumHeight(dp(48));
        if(brand){
            r.addView(new VaultIcon(this,"lock",INK),new LinearLayout.LayoutParams(dp(24),dp(24)));
            TextView title=label("Family Vault",21,INK,true,false);LinearLayout.LayoutParams lp=weight();lp.leftMargin=dp(8);r.addView(title,lp);
        }else{
            if(previous!=null)r.addView(iconAction("back","Back",previous),new LinearLayout.LayoutParams(dp(48),dp(48)));
            // A raw View measured WRAP_CONTENT may consume the entire ScrollView viewport.
            // No spacer is needed unless a trailing action must be pushed to the right.
            if(settings)r.addView(new View(this),new LinearLayout.LayoutParams(0,0,1));
        }
        if(settings)r.addView(iconAction("gear","Settings",this::settings),new LinearLayout.LayoutParams(dp(48),dp(48)));
        // Back-only toolbars contain fixed 48dp controls, never fill the viewport.
        // The brand toolbar can grow for accessibility text wrapping.
        body.addView(r,new LinearLayout.LayoutParams(-1,brand?-2:dp(48)));
    }
    void page(String title,Runnable previous){
        beginPage(previous);bar(true,null,false);
        TextView t=heading(title,32,true);t.setPadding(0,dp(3),0,dp(5));
        note("Sample files only");
    }
    Button button(String title,boolean primary,Runnable action){
        Button b=new Button(this);b.setAllCaps(false);b.setText(title);b.setTextSize(16);
        b.setTextColor(primary?Color.WHITE:INK);b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setBackgroundTintList(null);b.setStateListAnimator(null);b.setBackground(pressed(primary?GREEN:CARD,16,primary?0:BORDER));
        b.setMinHeight(dp(54));b.setPadding(dp(14),dp(10),dp(14),dp(10));append(body,b,10);click(b,null,action);return b;
    }
    LinearLayout actionCard(String title,String icon,boolean primary,Runnable action){
        LinearLayout r=row();r.setGravity(Gravity.CENTER);r.setMinimumHeight(dp(60));r.setPadding(dp(12),dp(12),dp(12),dp(12));
        r.setBackground(pressed(primary?GREEN:SAND,17,0));int fg=primary?Color.WHITE:INK;
        r.addView(new VaultIcon(this,icon,fg),new LinearLayout.LayoutParams(dp(25),dp(25)));
        TextView t=label(title,17,fg,true,false);t.setGravity(Gravity.CENTER);LinearLayout.LayoutParams lp=weight();lp.leftMargin=dp(10);r.addView(t,lp);click(r,title,action);return r;
    }
    void showNavigation(String active){
        navigation.removeAllViews();navigation.setVisibility(View.VISIBLE);navigation.setPadding(dp(12),dp(7),dp(12),dp(5));
        navItem("Home","home",active,this::home);navItem("Search","search",active,this::searchPage);navItem("Settings","gear",active,this::settings);
    }
    void navItem(String title,String icon,String active,Runnable action){
        int color=title.equals(active)?GREEN:INK;LinearLayout v=column();v.setGravity(Gravity.CENTER);v.setMinimumHeight(dp(58));
        v.setBackground(pressed(title.equals(active)?0xffe6e8d7:CARD,14,0));v.addView(new VaultIcon(this,icon,color),new LinearLayout.LayoutParams(dp(23),dp(23)));
        TextView t=label(title,12,color,title.equals(active),false);t.setGravity(Gravity.CENTER);v.addView(t);
        LinearLayout.LayoutParams lp=weight();lp.leftMargin=dp(3);lp.rightMargin=dp(3);navigation.addView(v,lp);click(v,title,action);
    }
    boolean allowOpenAction(){
        if(!session.active()&&vault==null)return true; // locked controls, including initial unlock
        KeyguardManager km=getSystemService(KeyguardManager.class);
        if(!session.valid(SystemClock.elapsedRealtime())||!km.isDeviceSecure()||km.isDeviceLocked()){
            lock("Session ended. Unlock again.");return false;
        }
        return true;
    }
    boolean abort(){
        boolean committed=false;
        if(operation!=null){
            committed=operation.cancel();
            if(committed&&operation.consumesInput)clearInput();
        }
        if(providerRead!=null)providerRead.cancel();
        backupFlow.cancelTransfer();
        operation=null;providerRead=null;epoch++;busy=false;
        return committed;
    }
    void clearAuth(){
        authPending=false;credentialPending=false;authReadyAt=0;authStartedAt=0;
        CancellationSignal current=auth;auth=null;
        handler.removeCallbacks(authExpiry);
        if(current!=null)current.cancel();
    }
    void discardVisibleState(){
        abort();releasePreview();vault=null;
        if(people!=null)people.clear();
        people=null;chosen=null;
    }
    void clearInput(){input=null;externalImport=false;setIntent(new Intent(Intent.ACTION_MAIN));}
    void cancelImport(){
        boolean external=externalImport;clearInput();
        if(external){lock("");finish();}
        else if(vault!=null&&session.valid(SystemClock.elapsedRealtime()))home();
        else if(session.valid(SystemClock.elapsedRealtime()))resumeSession();
        else lock("Import canceled.");
    }
    static boolean validUri(Uri uri){
        if(uri==null||!"content".equals(uri.getScheme())||uri.getAuthority()==null)return false;
        String authority=uri.getAuthority();
        return !authority.contains("@")&&!authority.equals("local.family.vault.bloodpilot.out")&&!authority.equals("local.family.vault.out")&&!authority.equals("local.family.vault.bloodnext.out");
    }
    static Uri singleUri(Intent intent){
        Uri stream=(Uri)intent.getParcelableExtra(Intent.EXTRA_STREAM);
        Uri data=intent.getData();
        ClipData clip=intent.getClipData();
        if(clip!=null&&clip.getItemCount()!=1)return null;
        Uri clipped=clip==null?null:clip.getItemAt(0).getUri();
        Uri value=stream!=null?stream:(data!=null?data:clipped);
        if((data!=null&&!data.equals(value))||(clipped!=null&&!clipped.equals(value)))return null;
        return value;
    }
    void pickDocument(){
        if(input!=null||pickerPending||busy||vault==null)return;
        if(!session.valid(SystemClock.elapsedRealtime())){lock("Unlock to import a document.");return;}
        Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/pdf","image/jpeg","image/png","image/webp"})
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        pickerPending=true;
        try{startActivityForResult(picker,PICK_DOCUMENT_REQUEST);}
        catch(ActivityNotFoundException|SecurityException e){
            pickerPending=false;pickerFeedback="No document picker available. Use Files or Photos → Share.";home();
        }
    }
    void pickResult(int result,Intent intent){
        pickerPending=false;pickerOutcome=true;
        if(result==RESULT_OK){
            Uri uri=null;
            try{if(intent!=null)uri=singleUri(intent);}catch(RuntimeException ignored){}
            if(validUri(uri)&&checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION)==android.content.pm.PackageManager.PERMISSION_GRANTED){
                input=uri;externalImport=false;pickerFeedback="";
            }else pickerFeedback="No readable PDF or photo was selected.";
        }else pickerFeedback="Import canceled. No file was saved.";
        if(resumed&&!stopped)resumeSession();
    }
    void lock(String message){lock(message,true);}
    void lock(String message,boolean revokeShare){
        backupFlow.reset();discardVisibleState();clearAuth();session.clear();
        if(revokeShare){Outlet.stop();sharing=false;}
        handler.removeCallbacks(timeout);
        beginPage(()->{launchUnlock.cancel();clearAuth();finish();});bar(true,null,false);
        if(launchUnlock.pending()){
            heading("Opening your vault…",28,true);
            note("Confirm your device unlock to continue.");
            return;
        }
        heading(input==null?"Vault locked":"Incoming file",30,true);
        if(!message.isEmpty())text(message,16,0xff983d25,true);
        note(input==null?"Use your device lock to continue.":"Unlock to choose a person. Nothing is saved until you confirm.");
        button("Try again",true,this::unlock);
        button("Use device PIN / pattern / password",false,this::unlockCredential);
        if(input!=null)button("Cancel import",false,this::cancelImport);
        else button("Close",false,this::finish);
        if(Outlet.hasLink())button("Revoke shared link",false,()->{Outlet.stop();sharing=false;lock("Link revoked.");});
    }
    boolean beginAuth(){
        if(authPending||authReadyAt!=0||stopped)return false;
        if(!getSystemService(KeyguardManager.class).isDeviceSecure()){
            lock("Set a device PIN, pattern or password first.");return false;
        }
        launchUnlock.cancel();
        authPending=true;authStartedAt=SystemClock.elapsedRealtime();
        ++epoch;
        handler.postDelayed(authExpiry,AUTH_WINDOW_MS);
        return true;
    }
    void unlock(){
        if(!beginAuth())return;
        int id=epoch;auth=new CancellationSignal();
        try {
            new BiometricPrompt.Builder(this).setTitle("Unlock Family Vault")
              .setAllowedAuthenticators(BiometricManager.Authenticators.DEVICE_CREDENTIAL |
                  BiometricManager.Authenticators.BIOMETRIC_STRONG).build()
              .authenticate(auth,getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
                public void onAuthenticationError(int code,CharSequence m){
                    if(id==epoch&&authPending)lock("Vault locked.");
                }
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r){
                    if(id==epoch&&authPending)markAuthSuccess();
                }
              });
        } catch(Exception e){lock("Device authentication unavailable. Try the device PIN option.");}
    }
    @SuppressWarnings("deprecation")
    void unlockCredential(){
        if(!beginAuth())return;
        try{
            Intent intent=getSystemService(KeyguardManager.class)
                .createConfirmDeviceCredentialIntent("Unlock Family Vault","Use your device screen lock.");
            if(intent==null)throw new IOException();
            credentialPending=true;credentialRequest=++credentialSequence;startActivityForResult(intent,credentialRequest);
        }catch(Exception e){lock("Device credential confirmation unavailable.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(backupFlow.result(request,result,data))return;
        if(request==PICK_DOCUMENT_REQUEST&&pickerPending){pickResult(result,data);return;}
        if(request==credentialRequest&&credentialPending&&authPending){
            credentialPending=false;
            if(result==RESULT_OK)markAuthSuccess();else lock("Vault locked.");
        }
    }
    void markAuthSuccess(){
        long now=SystemClock.elapsedRealtime();
        if(now-authStartedAt>AUTH_WINDOW_MS){lock("Authentication timed out.");return;}
        auth=null;authPending=false;credentialPending=false;
        authReadyAt=now;
        handler.removeCallbacks(authExpiry);handler.postDelayed(authExpiry,AUTH_RETURN_MS);
        finishAuthIfReady();
    }
    void finishAuthIfReady(){
        if(stopped||!resumed||authReadyAt==0)return;
        long now=SystemClock.elapsedRealtime();
        if(now-authReadyAt>AUTH_RETURN_MS||getSystemService(KeyguardManager.class).isDeviceLocked()){
            lock("Unlock again to continue.");return;
        }
        long authenticatedAt=authReadyAt;
        authReadyAt=0;authStartedAt=0;
        handler.removeCallbacks(authExpiry);
        session.begin(authenticatedAt);
        scheduleSession();
        openSession();
    }
    void scheduleSession(){
        handler.removeCallbacks(timeout);
        if(session.active())handler.postDelayed(timeout,session.remaining(SystemClock.elapsedRealtime()));
    }
    void resumeSession(){
        if(stopped||!resumed)return;
        if(!session.active()){
            if(pickerOutcome){
                pickerOutcome=false;
                lock(input!=null?"File selected. Unlock to choose a person.":pickerFeedback);
                pickerFeedback="";
            }
            return;
        }
        KeyguardManager km=getSystemService(KeyguardManager.class);
        if(!session.enter(SystemClock.elapsedRealtime())||!km.isDeviceSecure()||km.isDeviceLocked()){
            pickerOutcome=false;lock(input!=null?"File selected. Unlock to choose a person.":"Session ended. Unlock again.");return;
        }
        scheduleSession();
        if(busy)return;
        if(vault==null){openSession();return;}
        if(pickerOutcome){pickerOutcome=false;home();}
    }
    void openSession(){
        work("Opening vault",()->{
            Vault v=new Vault(getApplicationContext());
            Map<String,String> map=v.people();
            return new Result(()->{
                if(!session.valid(SystemClock.elapsedRealtime())){map.clear();lock("Session ended. Unlock again.");return;}
                vault=v;people=map;pickerOutcome=false;home();
            },map::clear);
        },null);
    }
    void work(String title,Callable<Result> job,Runnable failed){
        work(title,job,failed,IO);
    }
    void work(String title,Callable<Result> job,Runnable failed,ExecutorService executor){
        int id=++epoch;busy=true;
        Runnable stop=()->{
            boolean committed=abort();
            if(committed){
                discardVisibleState();
                pickerFeedback="Changes were saved before cancel.";
                if(session.valid(SystemClock.elapsedRealtime()))resumeSession();else lock("Changes saved. Unlock to review.");
            }else if(input!=null)cancelImport();
            else if(vault!=null&&session.valid(SystemClock.elapsedRealtime()))home();
            else lock("");
        };
        page(title,stop);
        body.addView(new ProgressBar(this));
        busy=false; Button b=button("Cancel",false,stop);busy=true;
        b.setOnClickListener(v->stop.run());
        try{executor.execute(()->{
            try{
                Result done=job.call();
                boolean posted=handler.post(()->{
                    if(id==epoch&&!stopped){
                        if(!session.valid(SystemClock.elapsedRealtime())){done.discard.run();lock("Session ended. Unlock again.");return;}
                        busy=false;operation=null;providerRead=null;
                        try{done.apply.run();}catch(RuntimeException e){done.discard.run();lock("Unable to display secure storage.");}
                    }else done.discard.run();
                });
                if(!posted)done.discard.run();
            }catch(Exception|OutOfMemoryError e){
                handler.post(()->{if(id==epoch&&!stopped){
                    if(!session.valid(SystemClock.elapsedRealtime())){lock("Session ended. Unlock again.");return;}
                    busy=false;operation=null;providerRead=null;
                    if(failed!=null && !(e instanceof java.security.GeneralSecurityException)) failed.run();
                    else lock("Unable to open secure storage. Unlock and try again.");
                }});
            }
        });}catch(RejectedExecutionException e){
            abort();
            page("Sender is not responding",this::home);
            note("Try a different PDF or photo sender after the current request ends.");
            button("Back to profiles",true,this::home);
            button("Lock vault",false,()->lock(""));
        }
    }
    List<DocumentSummary> summaries(String personId){
        return FolderListing.collect(vault,people,personId);
    }
    TextView avatar(String name,int size){
        TextView v=label(DocumentSummary.initial(name),size/2,INK,true,true);v.setGravity(Gravity.CENTER);v.setBackground(shape(SAND,size,0));
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return v;
    }
    LinearLayout familyTile(String id,String name,int count){
        boolean add=id==null;
        LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setMinimumHeight(dp(82));r.setPadding(dp(11),dp(12),dp(9),dp(12));
        r.setBackground(pressed(CARD,16,BORDER));
        if(add){
            LinearLayout plus=row();plus.setGravity(Gravity.CENTER);plus.setBackground(shape(0xffdce2c9,40,0));
            plus.addView(new VaultIcon(this,"plus",GREEN),new LinearLayout.LayoutParams(dp(24),dp(24)));
            r.addView(plus,new LinearLayout.LayoutParams(dp(43),dp(43)));
        }else r.addView(avatar(name,43),new LinearLayout.LayoutParams(dp(43),dp(43)));
        LinearLayout copy=column();copy.addView(label(name,16,INK,true,false));
        if(!add)copy.addView(label(count+(count==1?" file":" files"),13,MUTED,false,false));
        LinearLayout.LayoutParams lp=weight();lp.leftMargin=dp(9);r.addView(copy,lp);
        if(getResources().getConfiguration().screenWidthDp>=360)
            r.addView(new VaultIcon(this,"chevron",MUTED),new LinearLayout.LayoutParams(dp(17),dp(17)));
        click(r,add?"Add person":name+", "+DocumentSummary.count(count),add?this::add:()->choose(id,count));return r;
    }
    void familyGrid(Map<String,Integer> counts){
        List<View> tiles=new ArrayList<>();
        for(String id:people.keySet())tiles.add(familyTile(id,people.get(id),counts.containsKey(id)?counts.get(id):0));
        tiles.add(familyTile(null,"Add person",0));
        boolean two=getResources().getConfiguration().screenWidthDp>=350&&getResources().getConfiguration().fontScale<1.35f;
        for(int i=0;i<tiles.size();){
            LinearLayout r=row();r.setGravity(Gravity.TOP);r.addView(tiles.get(i++),two?weight():new LinearLayout.LayoutParams(-1,-2));
            if(two){
                LinearLayout.LayoutParams lp=weight();lp.leftMargin=dp(10);
                if(i<tiles.size())r.addView(tiles.get(i++),lp);else{
                    // Empty weight filler distributes width only; its height must be zero.
                    LinearLayout.LayoutParams filler=new LinearLayout.LayoutParams(0,0,1);filler.leftMargin=dp(10);
                    r.addView(new View(this),filler);
                }
            }
            append(body,r,9);
        }
    }
    void openSummary(DocumentSummary doc){preview(doc.personId,doc.id,0);}
    LinearLayout documentCard(DocumentSummary doc,boolean owner){
        LinearLayout r=row();r.setPadding(dp(11),dp(10),dp(10),dp(10));r.setBackground(pressed(CARD,15,BORDER));r.setMinimumHeight(dp(84));
        LinearLayout image=row();image.setGravity(Gravity.CENTER);image.setBackground(shape(SAND,9,BORDER));
        image.addView(new VaultIcon(this,"document",MUTED),new LinearLayout.LayoutParams(dp(29),dp(29)));
        r.addView(image,new LinearLayout.LayoutParams(dp(46),dp(58)));
        LinearLayout copy=column();copy.addView(label(doc.label(),16,INK,true,false));
        if(owner)copy.addView(label(doc.person,14,MUTED,false,false));copy.addView(label(doc.date(),12,MUTED,false,false));
        LinearLayout.LayoutParams lp=weight();lp.leftMargin=dp(13);r.addView(copy,lp);
        if(owner)r.addView(new VaultIcon(this,"chevron",MUTED),new LinearLayout.LayoutParams(dp(20),dp(20)));
        else r.addView(label("Open",13,GREEN,true,false),new LinearLayout.LayoutParams(-2,-2));
        click(r,"Open "+doc.label()+", "+doc.person+", "+doc.date(),()->openSummary(doc));return r;
    }
    void home(){
        if(vault==null||people==null){lock("Unlock to view your vault.");return;}
        if(backupFlow.onHome())return;
        chosen=null;beginPage(input==null?this::finish:this::cancelImport);bar(true,null,input==null);
        if(!pickerFeedback.isEmpty()){note(pickerFeedback);pickerFeedback="";}
        if(input!=null){
            heading("Choose a person",32,true);note("Import pending. Choose a destination to save this selected file. Cancel import to browse existing files.");
            Map<String,Integer> counts=new HashMap<>();for(String id:people.keySet())counts.put(id,vault.items(id).size());
            familyGrid(counts);button("Cancel import",false,this::cancelImport);return;
        }
        LinearLayout hero=row();hero.setPadding(0,dp(18),0,dp(12));
        TextView heroTitle=label("Your family,\norganized.",35,INK,false,true);heroTitle.setAccessibilityHeading(true);
        hero.addView(heroTitle,weight());
        if(getResources().getConfiguration().fontScale<1.35f&&getResources().getConfiguration().screenWidthDp>=350){
            VaultIcon leaf=new VaultIcon(this,"leaf",GREEN);hero.addView(leaf,new LinearLayout.LayoutParams(dp(77),dp(100)));
        }
        body.addView(hero,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout search=row();search.setPadding(dp(14),dp(13),dp(12),dp(13));search.setMinimumHeight(dp(53));search.setBackground(pressed(CARD,16,BORDER));
        search.addView(new VaultIcon(this,"search",INK),new LinearLayout.LayoutParams(dp(23),dp(23)));
        TextView searchLabel=label("Search people or documents",14,MUTED,false,false);LinearLayout.LayoutParams sl=weight();sl.leftMargin=dp(12);search.addView(searchLabel,sl);
        click(search,"Search people or documents",this::searchPage);append(body,search,5);
        append(body,actionCard("Import document / photo","upload",true,this::pickDocument),14);
        heading("Family",23,false);
        List<DocumentSummary> docs=summaries(null);Map<String,Integer> counts=new HashMap<>();
        for(DocumentSummary d:docs)counts.put(d.personId,counts.containsKey(d.personId)?counts.get(d.personId)+1:1);
        familyGrid(counts);heading("Recent",23,false);
        if(docs.isEmpty()){note("No documents yet. Import a PDF or photo to get started.");}
        for(int i=0;i<Math.min(5,docs.size());i++)append(body,documentCard(docs.get(i),true),8);
        if(Outlet.hasLink())button("Revoke shared link",false,()->{Outlet.stop();sharing=false;home();});
        gap(body,12);note("Offline · Encrypted · Sample files only");showNavigation("Home");
    }
    void searchPage(){
        if(vault==null||people==null||input!=null)return;
        beginPage(this::home);bar(true,null,true);heading("Find a document",32,true);
        note("Search by profile, document label or saved date.");
        EditText query=new EditText(this);query.setHint("Search your vault");query.setSingleLine(true);query.setTextColor(INK);query.setHintTextColor(MUTED);
        query.setTextSize(16);query.setPadding(dp(15),dp(10),dp(15),dp(10));query.setMinHeight(dp(53));query.setBackground(shape(CARD,15,BORDER));
        query.setSaveEnabled(false);query.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});append(body,query,12);
        LinearLayout results=column();append(body,results,14);List<DocumentSummary> docs=summaries(null);
        Map<String,Integer> counts=new HashMap<>();for(DocumentSummary d:docs)counts.put(d.personId,counts.containsKey(d.personId)?counts.get(d.personId)+1:1);
        Runnable filter=()->{
            results.removeAllViews();String q=query.getText().toString().trim().toLowerCase(Locale.ROOT);
            if(!q.isEmpty())for(String id:people.keySet())if(people.get(id).toLowerCase(Locale.ROOT).contains(q))append(results,familyTile(id,people.get(id),counts.getOrDefault(id,0)),8);
            int n=0;for(DocumentSummary d:docs)if(d.matches(q)){if(n<100)append(results,documentCard(d,true),8);n++;}
            if(n>100)results.addView(label("Showing first 100 of "+n+" matches. Refine your search.",14,MUTED,false,false));
            if(n==0)results.addView(label("No matching documents",15,MUTED,false,false));
        };
        query.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){if(query.isAttachedToWindow()&&vault!=null&&allowOpenAction())filter.run();}
            public void afterTextChanged(Editable e){}
        });
        filter.run();showNavigation("Search");
    }
    void settings(){
        if(vault==null||input!=null)return;
        beginPage(this::home);bar(true,null,false);heading("Settings",33,true);
        heading("Security",20,false);note("Your documents stay offline, encrypted in this device’s app storage.");
        append(body,actionCard("Lock vault","lock",true,()->lock("")),12);
        note("One unlock lasts up to 4½ minutes. Screen-off and manual lock protect all folders.");
        note("Screenshots are allowed while browsing your unlocked vault. Captured copies can remain outside the vault; handle them carefully.");
        if(Outlet.hasLink())button("Revoke shared link",false,()->{Outlet.stop();sharing=false;settings();});
        heading("Storage and recovery",20,false);
        note("Save an encrypted portable backup to a document provider, including Google Drive when available. Restore requires your recovery passphrase.");
        button("Backup & recovery",false,backupFlow::show);
        heading("About this build",20,false);note("Family Vault · Experimental sample-only");
        note(BloodIndex.status());note("Original filenames, categories, scanning and document editing are future features.");
        showNavigation("Settings");
    }
    void add(){
        page("New profile",this::home);
        EditText name=new EditText(this); name.setHint("First name or nickname");
        name.setSingleLine(); name.setSaveEnabled(false);name.setTextColor(INK);name.setHintTextColor(MUTED);
        name.setBackground(shape(CARD,14,BORDER));name.setPadding(dp(16),dp(12),dp(16),dp(12));name.setMinHeight(dp(54));
        name.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        append(body,name,12);
        button("Create profile",true,()->{
            String label=Bounded.clean(name.getText().toString());
            if(label.isEmpty()){name.setError("Enter a name");return;}
            for(String s:people.values())if(s.equalsIgnoreCase(label)){name.setError("Already in use");return;}
            Vault v=vault;
            CommitToken token=operation=new CommitToken(false,SystemClock::elapsedRealtime,session.deadline());
            work("Creating profile",()->{
                String id=v.add(label,token);
                return new Result(()->{people.put(id,label);choose(id);});
            },null);
        });
        button("Back",false,this::home);
    }
    void choose(String id){choose(id,-1);}
    void choose(String id,int homeCount){
        if(people==null||vault==null||!people.containsKey(id)){home();return;}
        chosen=id;
        if(input==null){folder(id,false,true,homeCount);return;}
        page("Save a copy?",this::home);
        note("Destination");
        text(people.get(id),24,INK,true);
        note("PDF, JPEG, PNG or WebP up to 8 MiB. The original stays in its app. The copy gets a new name.");
        button("Save to "+people.get(id),true,this::save);
        button("Choose another person",false,this::home);
        button("Cancel import",false,this::cancelImport);
    }
    void save(){
        Vault v=vault;String person=chosen;Uri uri=input;
        CommitToken token=operation=new CommitToken(true,SystemClock::elapsedRealtime,session.deadline());
        ImportRead read=providerRead=new ImportRead(token);
        work("Checking and saving",()->{
            byte[] bytes=read.read(getContentResolver(),uri);
            try{
                token.requireActive();
                Preview check=new Preview(bytes,0);check.bitmap.recycle();
                token.requireActive();v.save(person,bytes,token);
                return new Result(()->{clearInput();folder(person,true,true);});
            }finally{Arrays.fill(bytes,(byte)0);}
        },()->{
            page("Copy not saved",this::cancelImport);
            note("Check read access and available space. Share a valid PDF, JPEG, PNG or WebP up to 8 MiB.");
            button("Try again",true,()->choose(chosen));button("Close",false,this::cancelImport);
        },IMPORT_IO);
    }
    String title(String id){
        String[] parts=id.split("\\.");
        return new java.text.SimpleDateFormat("dd MMM yyyy  ·  HH:mm",Locale.getDefault())
            .format(new Date(Long.parseLong(parts[2])))+"  /  "+parts[3].substring(0,4);
    }
    void folder(String personId,boolean saved,boolean newest){folder(personId,saved,newest,-1);}
    void folder(String personId,boolean saved,boolean newest,int expectedCount){
        if(vault==null||personId==null||people==null||!people.containsKey(personId)){home();return;}
        chosen=personId;
        List<DocumentSummary> docs;
        try{docs=summaries(personId);}catch(RuntimeException unavailable){
            beginPage(this::home);bar(false,this::home,false);
            heading("Folder unavailable",28,true);note("Could not read the folder index. No documents were changed.");
            button("Retry folder",true,()->folder(personId,false,newest));button("All family profiles",false,this::home);return;
        }
        beginPage(this::home);bar(false,this::home,false);
        LinearLayout hero=row();hero.setPadding(0,dp(20),0,dp(12));
        hero.addView(avatar(people.get(personId),68),new LinearLayout.LayoutParams(dp(68),dp(68)));
        LinearLayout info=column();TextView name=label(people.get(personId),33,INK,true,true);name.setAccessibilityHeading(true);info.addView(name);
        info.addView(label(DocumentSummary.count(docs.size()),16,MUTED,false,false));LinearLayout.LayoutParams il=weight();il.leftMargin=dp(16);hero.addView(info,il);body.addView(hero);
        if(saved)text("Copy saved successfully.",15,GREEN,true);
        heading("Documents ("+docs.size()+")",22,false);
        if(expectedCount>=0&&expectedCount!=docs.size())
            note("Home showed "+expectedCount+"; refreshed folder found "+docs.size()+". No records were removed.");
        if(docs.isEmpty()){
            note("No saved copies found in this profile. The listing checks both indexes. No records were removed.");
            note("Java and Blood test apps keep separate vaults. Check the app where you imported the documents.");
        }
        else{
            if(docs.size()>1){
                LinearLayout sort=row();sort.setMinimumHeight(dp(48));sort.setPadding(dp(2),0,dp(8),0);sort.setBackground(pressed(PAPER,12,0));
                TextView order=label("Sort: "+(newest?"Latest first":"Oldest first"),15,INK,true,false);sort.addView(order,weight());sort.addView(new VaultIcon(this,"chevron",MUTED),new LinearLayout.LayoutParams(dp(20),dp(20)));
                click(sort,"Change sort order",()->folder(personId,false,!newest));append(body,sort,3);
            }
            if(!newest)Collections.reverse(docs);for(DocumentSummary doc:docs)append(body,documentCard(doc,false),9);
        }
        append(body,actionCard("Import document / photo","upload",true,this::pickDocument),14);
        button("Refresh folder",false,()->folder(personId,false,newest));
        note(BloodIndex.status());
        button("All family profiles",false,this::home);
        showNavigation("Home");
    }
    boolean validDocumentOwner(String personId,String id){
        return people!=null&&vault!=null&&people.containsKey(personId)&&FolderListing.owns(personId,id);
    }
    void preview(String personId,String id,int index){
        if(!validDocumentOwner(personId,id)){home();return;}
        chosen=personId;
        Vault v=vault;
        work("Opening file",()->{
            byte[] bytes=v.open(id);
            Preview p;long byteCount=bytes.length;
            try{p=new Preview(bytes,index);}finally{Arrays.fill(bytes,(byte)0);}
            return new Result(()->{
                beginPage(()->folder(personId,false,true));bar(false,()->folder(personId,false,true),false);
                DocumentSummary doc=new DocumentSummary(personId,people.get(personId),id);
                String type="application/pdf".equals(p.mime)?"PDF document":"Photo";
                heading(type,30,false);note(p.extension.substring(1).toUpperCase(Locale.ROOT)+" · "+DocumentSummary.size(byteCount)+" · "+people.get(personId));
                note(doc.label()+" · "+doc.date());
                LinearLayout frame=column();frame.setPadding(dp(7),dp(7),dp(7),dp(7));frame.setBackground(shape(CARD,13,BORDER));
                ImageView img=new ImageView(this);displayed=p.bitmap;displayedImage=img;
                img.setImageBitmap(p.bitmap);img.setAdjustViewBounds(true);img.setMaxHeight(dp(600));img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                img.setContentDescription("Document preview, page "+(index+1));frame.addView(img,-1,-2);append(body,frame,14);
                if(p.pages>1){
                    LinearLayout controls=row();controls.setGravity(Gravity.CENTER);controls.setBackground(shape(SAND,24,0));controls.setPadding(dp(8),dp(3),dp(8),dp(3));
                    LinearLayout prev=iconAction("left","Previous page",()->preview(personId,id,index-1));
                    prev.setEnabled(index>0);prev.setAlpha(index>0?1f:.35f);controls.addView(prev,new LinearLayout.LayoutParams(dp(48),dp(48)));
                    TextView count=label((index+1)+" / "+p.pages,16,INK,true,false);count.setGravity(Gravity.CENTER);controls.addView(count,weight());
                    LinearLayout next=iconAction("chevron","Next page",()->preview(personId,id,index+1));
                    next.setEnabled(index+1<p.pages);next.setAlpha(index+1<p.pages?1f:.35f);controls.addView(next,new LinearLayout.LayoutParams(dp(48),dp(48)));append(body,controls,14);
                }
                append(body,actionCard("Share a copy","share",true,()->{
                    page("Share outside?",()->preview(personId,id,index));
                    note("The receiving app can keep this entire file, including embedded metadata. Read access expires after two minutes.");
                    button("Choose recipient",true,()->share(personId,id,p.mime,p.extension));
                    button("Cancel",false,()->preview(personId,id,index));
                }),18);
                button("Back to folder",false,()->folder(personId,false,true));button("Lock vault",false,()->lock(""));
            },()->{if(!p.bitmap.isRecycled())p.bitmap.recycle();});
        },()->{
            page("Preview unavailable",()->folder(personId,false,true));
            note("This page or document could not be displayed. The saved file was not changed.");
            button("Back to folder",true,()->folder(personId,false,true));
            button("Lock vault",false,()->lock(""));
        });
    }
    void share(String personId,String id,String mime,String extension){
        if(!validDocumentOwner(personId,id)){home();return;}
        Vault v=vault;
        work("Preparing copy",()->{
            byte[] bytes=v.open(id);
            return new Result(()->{
                try{
                    Uri uri=Outlet.issue(bytes,mime,"Copy"+extension);
                    Intent send=new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri);
                    send.setClipData(ClipData.newRawUri("Copy",uri));
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    sharing=true;
                    page("Share a copy",this::home);
                    note("Read access expires after two minutes. A recipient may keep the copy.");
                    button("Back to profiles",true,this::home);
                    button("Revoke shared link",false,()->{Outlet.stop();sharing=false;home();});
                    button("Lock vault",false,()->lock(""));
                    startActivity(Intent.createChooser(send,"Share a copy"));
                }catch(Exception e){Outlet.stop();Arrays.fill(bytes,(byte)0);sharing=false;lock("Sharing unavailable.");}
            },()->Arrays.fill(bytes,(byte)0));
        },null);
    }
}
