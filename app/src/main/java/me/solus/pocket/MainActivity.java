package me.solus.pocket;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import org.json.*;

public class MainActivity extends Activity {
    static final int BG=0xff141419, PANEL=0xff22222c, BORDER=0xff34333e, FG=0xffeeedf5, MUTED=0xffaaa5b6, ACCENT=0xffb9a4f5;
    static final int FOLDER=100, LLM_MODEL=101, STT_MODEL=102, MIC=111, LOC=112, NOTIFY=113, BACK_LOC=114;
    NoteStore store; LinearLayout shell,body,nav; ScrollView scroll; TextView status,clock,dateLabel,queueLabel; ImageButton mic;
    final Handler main=new Handler(Looper.getMainLooper()); final ExecutorService io=Executors.newSingleThreadExecutor(), analysisIO=Executors.newSingleThreadExecutor();
    String screen="capture"; WavRecorder recorder; ZonedDateTime recordTime; File recording; volatile boolean busy=false, importing=false; volatile String captureStatus="";
    LocalDate editDate; EditText editor; String editBase,editTree; boolean updatingEditor=false; Runnable autosave; boolean editDirty=false;
    MediaPlayer player; final File[] modelFiles=new File[2]; volatile String memoryAnswer=""; List<MemoryIndex.Hit> memoryHits=new ArrayList<>(); String memoryQuestion=""; boolean memoryWorking=false; int memorySourcePage=0;
    boolean vaultBusy=false,background=false,pickerOpen=false,lockPending=false;volatile boolean disposed=false;
    CancellationSignal biometricCancel;AlertDialog activeDialog;
    final UnlockPromptPolicy unlockPromptPolicy=new UnlockPromptPolicy();
    byte[] gateBiometricMeta;boolean resumed=false;
    final VaultLockTimer lockTimer=new VaultLockTimer();
    final Runnable autoLock=()->checkAutoLock();
    final Runnable lockRetry=()->{if(lockPending)lockVault();};


    @Override public void onCreate(Bundle b){
        super.onCreate(b);if(!TranscriptionQueue.running()){File[] stale=getCacheDir().listFiles((d,n)->n.matches("(play|queued)-.*\\.wav"));if(stale!=null)for(File f:stale)f.delete();}store=new NoteStore(this);store.lock();store.releaseStaleGrants();applyPrivacy(getWindow());modelFiles[0]=new File(getFilesDir(),"memory.gguf");modelFiles[1]=new File(getFilesDir(),"speech.bin");
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        HomeMonitor.channels(this);Reminders.channel(this);TranscriptionQueue.wake(this);Reminders.schedule(this,false);if(!store.ready())showGate();else if("me.solus.pocket.SHOW_REMINDERS".equals(getIntent().getAction()))showReminders();else showCapture();main.post(tick);
    }
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);
        if(!ensureFolder())return;
        if("me.solus.pocket.SHOW_REMINDERS".equals(i.getAction())&&recorder==null&&flushEdit())showReminders();
    }
    private final Runnable tick=new Runnable(){public void run(){if(clock!=null&&"capture".equals(screen)){ZonedDateTime now=ZonedDateTime.now();clock.setText(now.format(DateTimeFormatter.ofPattern("h:mm a")));if(dateLabel!=null)dateLabel.setText(now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")));}if(queueLabel!=null)queueLabel.setText(TranscriptionQueue.label(MainActivity.this));main.postDelayed(this,1000);}};
    void applyPrivacy(Window window){
        if(window==null)return;
        if(store.prefs.getBoolean("screen_privacy",true))window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(Build.VERSION.SDK_INT>=31)window.setHideOverlayWindows(true);
    }
    void showDialog(AlertDialog dialog){activeDialog=dialog;applyPrivacy(dialog.getWindow());dialog.show();applyPrivacy(dialog.getWindow());}
    int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    GradientDrawable bg(int color,float rad){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(rad));return d;}
    GradientDrawable bordered(int color,float rad,int stroke){GradientDrawable d=bg(color,rad);d.setStroke(dp(1),stroke);return d;}
    LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    TextView text(String s,float size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setGravity(Gravity.START);t.setLineSpacing(dp(3),1);return t;}
    TextView title(String s,float size){TextView t=text(s,size,FG);t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    TextView button(String label,Runnable onClick){TextView t=text(label,15,FG);t.setGravity(Gravity.CENTER);t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);t.setPadding(dp(14),dp(12),dp(14),dp(12));t.setBackground(bg(PANEL,14));t.setOnClickListener(v->onClick.run());t.setFocusable(true);return t;}
    TextView accentButton(String label,Runnable onClick){TextView t=button(label,onClick);t.setTextColor(BG);t.setBackground(bg(ACCENT,14));return t;}
    void gap(LinearLayout l,int h){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(h)));}
    void add(LinearLayout l,View v){l.addView(v,new LinearLayout.LayoutParams(-1,-2));}
    void pad(View v,int n){v.setPadding(dp(n),dp(n),dp(n),dp(n));}
    void divider(LinearLayout l){View v=new View(this);v.setBackgroundColor(BORDER);l.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));}
    void section(String s){gap(body,22);add(body,title(s,19));gap(body,10);}
    void detail(String s){add(body,text(s,14,MUTED));gap(body,8);}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    void fail(Exception e){toast(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage());}
    EditText input(String hint,String value,boolean multi){EditText e=new EditText(this);e.setTextColor(FG);e.setHintTextColor(MUTED);e.setTextSize(16);e.setHint(hint);e.setText(value);e.setSingleLine(!multi);e.setGravity(Gravity.TOP|Gravity.START);e.setBackground(bordered(PANEL,14,BORDER));pad(e,14);if(multi)e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);e.setSaveEnabled(false);e.addTextChangedListener(new TextWatcher(){
        public void beforeTextChanged(CharSequence s,int st,int count,int after){}
        public void onTextChanged(CharSequence s,int st,int before,int count){noteInteraction();}
        public void afterTextChanged(Editable e){}
    });return e;}
    void base(String page,String heading,boolean bottom){
        screen=page;if("unlock".equals(page))getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);else applyPrivacy(getWindow());status=null;queueLabel=null;clock=null;dateLabel=null;mic=null;editor=null;editDate=null;
        shell=col();shell.setBackgroundColor(BG);shell.setFocusableInTouchMode(true);
        shell.setOnApplyWindowInsetsListener((view,insets)->{
            if(Build.VERSION.SDK_INT>=30){android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());view.setPadding(i.left,i.top,i.right,i.bottom);}
            else view.setPadding(0,insets.getSystemWindowInsetTop(),0,insets.getSystemWindowInsetBottom());return insets;
        });
        LinearLayout top=row();top.setPadding(dp(20),dp(12),dp(20),dp(12));
        if(!bottom&&!"unlock".equals(page)){TextView back=button("‹",this::backPage);back.setPadding(dp(12),dp(8),dp(12),dp(8));top.addView(back);View sp=new View(this);top.addView(sp,new LinearLayout.LayoutParams(dp(12),1));}
        TextView name=title(heading,25);if("Solus".equals(heading))name.setTextColor(ACCENT);
        top.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        if(!"settings".equals(page)&&!"unlock".equals(page)){TextView settings=button("Settings",()->navigate("settings"));settings.setTextSize(13);settings.setPadding(dp(12),dp(8),dp(12),dp(8));top.addView(settings);}
        if(!"unlock".equals(page)){add(shell,top);divider(shell);}
        scroll=new ScrollView(this);scroll.setFillViewport(true);body=col();body.setPadding(dp(20),dp(20),dp(20),dp(24));scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        if(bottom){divider(shell);nav=row();nav.setPadding(dp(8),dp(7),dp(8),dp(8));for(String p:new String[]{"capture","notes","memory","reminders"}){
            String name2=p.substring(0,1).toUpperCase(Locale.ROOT)+p.substring(1);TextView b=button(name2,()->navigate(p));b.setTextSize(13);b.setPadding(dp(4),dp(8),dp(4),dp(8));b.setTextColor(p.equals(page)?ACCENT:MUTED);b.setBackground(bg(p.equals(page)?PANEL:BG,14));nav.addView(b,new LinearLayout.LayoutParams(0,dp(52),1));
        }add(shell,nav);}
        setContentView(shell);shell.requestFocus();shell.requestApplyInsets();
    }
    void navigate(String p){
        if(!ensureFolder())return;
        if(recorder!=null){toast("Stop recording first");return;}
        if(!flushEdit())return;
        hideKeyboard();
        switch(p){case "notes":showNotes("");break;case "memory":showMemory();break;case "reminders":showReminders();break;case "settings":showSettings();break;default:showCapture();}
    }
    void hideKeyboard(){try{((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(shell.getWindowToken(),0);}catch(Exception ignored){}}

    EditText passwordInput(String hint){
        EditText e=input(hint,"",false);e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});return e;
    }
    char[] takePassword(EditText e){char[] p=new char[e.length()];e.getText().getChars(0,e.length(),p,0);e.setText("");return p;}
    int lockMinutes(){return VaultLockTimer.validMinutes(store.prefs.getInt("vault_lock_minutes",VaultLockTimer.DEFAULT_MINUTES));}
    boolean deadlinePassed(){return lockTimer.expired(SystemClock.elapsedRealtime());}
    void scheduleAutoLock(){
        main.removeCallbacks(autoLock);
        long left=lockTimer.remaining(SystemClock.elapsedRealtime());
        if(left>=0)main.postDelayed(autoLock,left);
    }
    void resetAutoLock(boolean away){
        if(store==null||!store.ready()||lockPending)return;
        lockTimer.reset(SystemClock.elapsedRealtime(),lockMinutes(),away);scheduleAutoLock();
    }
    void checkAutoLock(){
        if(store==null||!store.ready()||lockPending)return;
        if(!deadlinePassed()){scheduleAutoLock();return;}
        // A user-initiated recording is active use; allow it to finish.
        if(recorder!=null&&!background){resetAutoLock(false);return;}
        lockVault();
    }
    void noteInteraction(){
        if(store==null||background||lockPending||!store.ready())return;
        if(deadlinePassed()&&recorder==null){lockVault();return;}
        resetAutoLock(false);
    }
    @Override public void onUserInteraction(){super.onUserInteraction();noteInteraction();}
    void clearMemory(){memoryQuestion="";memoryAnswer="";memoryHits=new ArrayList<>();memorySourcePage=0;}
    void lockVault(){
        if(store==null)return;
        main.removeCallbacks(autoLock);main.removeCallbacks(lockRetry);lockTimer.clear();
        if(recorder!=null)stopRecording();
        if(activeDialog!=null){activeDialog.dismiss();activeDialog=null;}
        if(autosave!=null)main.removeCallbacks(autosave);
        if(player!=null){player.release();player=null;}
        if(biometricCancel!=null){biometricCancel.cancel();biometricCancel=null;}
        if(editDirty&&editor!=null&&editDate!=null&&store.ready()){
            try{store.saveConflictDraft(editDate,editor.getText().toString());editDirty=false;toast("Unsaved changes saved as an encrypted recovery draft");}
            catch(Exception e){toast("Could not save unsaved changes; keep Solus open and copy them");if(!background&&!isFinishing()&&!isDestroyed()){lockPending=false;resetAutoLock(false);return;}}
        }
        hideKeyboard();clearMemory();TranscriptionQueue.stopAfterCurrent();
        // Finish an in-flight durable capture or vault operation, but hide private UI immediately.
        if(busy||vaultBusy){
            boolean first=!lockPending;lockPending=true;
            if(first&&!isFinishing()&&!isDestroyed())showGate();
            main.postDelayed(lockRetry,300);return;
        }
        lockPending=false;
        store.lock();editBase=null;editTree=null;editDirty=false;captureStatus="";
        if(!isFinishing()&&!isDestroyed())showGate();
    }
    void gateDetail(String message){TextView t=text(message,14,MUTED);t.setGravity(Gravity.CENTER);add(body,t);gap(body,12);}
    void showGate(){
        gateBiometricMeta=null;
        base("unlock","Solus vault",false);body.setGravity(Gravity.CENTER);
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.ic_solus);logo.setContentDescription("Solus");
        LinearLayout.LayoutParams logoSize=new LinearLayout.LayoutParams(dp(72),dp(72));logoSize.gravity=Gravity.CENTER;body.addView(logo,logoSize);gap(body,12);
        TextView name=title("Solus",30);name.setGravity(Gravity.CENTER);name.setTextColor(ACCENT);add(body,name);gap(body,20);
        if(vaultBusy||lockPending){gateDetail("Securing your vault…");return;}
        if(!store.folderReady()){gateDetail("Choose a local folder for your encrypted memories.");add(body,accentButton("Choose notes folder",this::chooseFolder));return;}
        try{
            byte[] meta=store.envelope();boolean create=meta==null;
            if(VaultSession.authenticated(store.activeTree())&&!store.ready()){
                gateDetail("Unencrypted Solus files need migration. Back up your notes and pause desktop sync first. Each original will be removed only after its encrypted copy has been verified.");
                add(body,accentButton("Encrypt existing files",()->finishVault(true)));
                gap(body,10);add(body,button("Lock vault",this::lockVault));return;
            }
            gateDetail(create?"Create a password of at least 12 characters. Save it somewhere safe: there is no password reset. Back up existing notes before migration.":"Unlock your vault");
            EditText pass=passwordInput("Vault password");add(body,pass);gap(body,8);
            EditText confirm=create?passwordInput("Confirm password"):null;
            if(create){add(body,confirm);gap(body,8);}
            add(body,accentButton(create?"Create encrypted vault":"Unlock",()->{
                unlockPromptPolicy.manual();char[] p=takePassword(pass);
                if(create){char[] q=takePassword(confirm);boolean match=Arrays.equals(p,q);Arrays.fill(q,'\0');if(!match){Arrays.fill(p,'\0');toast("Passwords do not match");return;}}
                hideKeyboard();vaultBusy=true;showGate();
                io.execute(()->{Exception failure=null;try{if(disposed)throw new IOException("Unlock cancelled");store.signIn(p,create);if(disposed)throw new IOException("Unlock cancelled");if(!store.hasLegacy())store.finishUnlock(false);VaultBiometric.rememberMethod(this,VaultSession.meta(store.activeTree()),false);}catch(Exception e){failure=e;store.lock();}finally{Arrays.fill(p,'\0');}
                    final Exception f=failure;final long completed=VaultSession.epoch();main.post(()->{vaultBusy=false;if(completed!=VaultSession.epoch()&&disposed)return;if(f!=null&&!disposed)fail(f);afterUnlock();});});
            }));
            if(!create&&VaultBiometric.enabled(this,meta)){gateBiometricMeta=meta.clone();gap(body,12);add(body,button("Unlock with fingerprint",()->biometricUnlock(meta)));}
            gap(body,12);add(body,button("Choose a different folder",this::chooseFolder));
        }catch(Exception e){gateDetail(e.getMessage()==null?"Vault unavailable":e.getMessage());add(body,button("Choose a different folder",this::chooseFolder));}
        main.post(this::maybeAutoFingerprint);
    }
    void maybeAutoFingerprint(){
        byte[] m=gateBiometricMeta;
        boolean visible=resumed&&!background&&!pickerOpen&&!vaultBusy&&!lockPending&&!disposed&&!isFinishing()&&!isDestroyed()&&"unlock".equals(screen)&&hasWindowFocus()&&biometricCancel==null&&!store.ready();
        if(!visible||m==null)return;
        if(unlockPromptPolicy.claim(VaultBiometric.lastFingerprint(this,m),VaultBiometric.enabled(this,m),true))biometricUnlock(m);
    }
    @Override public void onWindowFocusChanged(boolean hasFocus){super.onWindowFocusChanged(hasFocus);if(hasFocus)main.post(this::maybeAutoFingerprint);}
    void afterUnlock(){
        if(background||lockPending||isDestroyed()||isFinishing()){lockVault();return;}
        if(store.ready()){unlockPromptPolicy.reset();gateBiometricMeta=null;resetAutoLock(false);TranscriptionQueue.wake(this);showCapture();}else showGate();
    }
    void finishVault(boolean migrate){
        vaultBusy=true;showGate();
        io.execute(()->{Exception failure=null;try{if(disposed)throw new IOException("Unlock cancelled");store.finishUnlock(migrate);}catch(Exception e){failure=e;}final Exception f=failure;final long completed=VaultSession.epoch();
            main.post(()->{vaultBusy=false;if(completed!=VaultSession.epoch()&&disposed)return;if(f!=null&&!disposed)fail(f);afterUnlock();});});
    }
    void biometricUnlock(byte[] m){
        if(biometricCancel!=null||vaultBusy||lockPending||disposed||background||!"unlock".equals(screen))return;
        unlockPromptPolicy.manual();hideKeyboard();
        final String tree=store.activeTree();final long epoch=VaultSession.epoch();
        try{biometricCancel=VaultBiometric.prompt(this,m,null,(k,error)->{
            biometricCancel=null;
            if(error!=null){if(epoch==VaultSession.epoch()&&!background&&!disposed)fail(error);return;}
            try{if(background||lockPending||epoch!=VaultSession.epoch()||!tree.equals(store.activeTree())||!Arrays.equals(m,store.envelope()))return;
                if(k==null||k.length!=32)throw new IOException("Invalid fingerprint key");
                VaultSession.open(tree,k,m);VaultBiometric.rememberMethod(this,m,true);if(store.hasLegacy())showGate();else finishVault(false);
            }catch(Exception e){store.lock();fail(e);showGate();}finally{if(k!=null)Arrays.fill(k,(byte)0);}
        });}catch(Exception e){fail(e);}
    }
    void enrollBiometric(byte[] m)throws Exception{
        byte[] k=VaultSession.key(store.activeTree());
        try{biometricCancel=VaultBiometric.prompt(this,m,k,(ignored,error)->{biometricCancel=null;if(error!=null)fail(error);else toast("Fingerprint unlock enabled");if(store.ready()&&"settings".equals(screen))showSettings();});}
        catch(Exception e){Arrays.fill(k,(byte)0);throw e;}
    }
    void changePassword(){
        if(!store.ready()||busy||vaultBusy||memoryWorking){toast("Finish the current operation first");return;}
        LinearLayout panel=col();pad(panel,18);EditText old=passwordInput("Current password"),fresh=passwordInput("New password (12+ characters)"),again=passwordInput("Confirm new password");add(panel,old);gap(panel,8);add(panel,fresh);gap(panel,8);add(panel,again);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Change vault password").setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Change",null).create();
        dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
            char[] a=takePassword(old),n=takePassword(fresh),q=takePassword(again);boolean match=Arrays.equals(n,q);Arrays.fill(q,'\0');
            if(!match||n.length<12){Arrays.fill(a,'\0');Arrays.fill(n,'\0');toast("Use matching passwords of at least 12 characters");return;}
            dialog.dismiss();vaultBusy=true;base("unlock","Solus vault",false);detail("Updating password…");io.execute(()->{Exception failure=null;boolean removed=false;try{byte[] prior=VaultSession.meta(store.activeTree());removed=store.changePassword(a,n);try{VaultBiometric.disable(this,prior);}catch(Exception ignored){}}
                catch(Exception e){failure=e;}finally{Arrays.fill(a,'\0');Arrays.fill(n,'\0');}
                final Exception f=failure;final boolean clean=removed;main.post(()->{vaultBusy=false;if(f!=null)fail(f);else toast(clean?"Password changed":"Password changed, but the old vault header could not be deleted. Remove the obsolete header and copies manually.");if(background||lockPending||isDestroyed()||isFinishing())lockVault();else {resetAutoLock(false);showSettings();}});});
        }));showDialog(dialog);
    }
    void showCapture(){
        if(!ensureFolder())return;
        base("capture","Solus",true);body.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView d=title(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d")),23);d.setGravity(Gravity.CENTER);dateLabel=d;add(body,d);
        clock=text(ZonedDateTime.now().format(DateTimeFormatter.ofPattern("h:mm a")),16,MUTED);clock.setGravity(Gravity.CENTER);add(body,clock);
        gap(body,32);
        mic=new ImageButton(this);mic.setImageResource(R.drawable.ic_mic);mic.setScaleType(ImageView.ScaleType.CENTER);mic.setBackground(bg(ACCENT,80));mic.setContentDescription("Start voice recording");
        LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(dp(120),dp(120));mp.gravity=Gravity.CENTER;
        body.addView(mic,mp);mic.setOnClickListener(v->{if(recorder!=null)stopRecording();else startRecording();});
        gap(body,15);status=text(captureStatus.isEmpty()?"Tap to record":captureStatus,15,MUTED);status.setGravity(Gravity.CENTER);add(body,status);
        if(recorder!=null)recordUi(true);
        queueLabel=text(TranscriptionQueue.label(this),13,MUTED);queueLabel.setGravity(Gravity.CENTER);add(body,queueLabel);
        gap(body,28);TextView write=button("Write instead",()->writeDialog());add(body,write);
        gap(body,12);TextView today=button("Open today's note",()->{if(recorder==null&&ensureFolder())showTimeline(LocalDate.now());});add(body,today);
        if(!store.ready()){gap(body,20);add(body,accentButton("Choose notes folder",this::chooseFolder));detail("Your notes and voice recordings will be saved as ordinary files in that folder.");}
        else if(!modelFiles[1].isFile()){gap(body,20);detail("Voice recordings are saved now. Import the speech model in Settings to transcribe them offline.");}
    }
    private boolean ensureFolder(){
        if(lockPending){showGate();return false;}
        if(store.ready()&&deadlinePassed()&&recorder==null){lockVault();return false;}
        if(store.ready())return true;showGate();return false;
    }
    void writeDialog(){
        if(busy){toast("Finishing the previous capture");return;}if(!ensureFolder())return;
        final ZonedDateTime z=ZonedDateTime.now();EditText e=input("What do you want to remember?","",true);e.setMinLines(5);
        LinearLayout panel=col();panel.setPadding(dp(18),0,dp(18),0);add(panel,e);
        gap(panel,8);EditText people=input("People (optional, comma-separated)","",false);add(panel,people);
        gap(panel,8);EditText topics=input("Topics (optional, comma-separated)","",false);add(panel,topics);
        CheckBox decision=new CheckBox(this);decision.setText("Record as a decision");decision.setTextColor(FG);add(panel,decision);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("New memory").setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();
        dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{String s=e.getText().toString().trim();if(s.isEmpty()){e.setError("Write something first");return;}try{String extra=(people.getText().toString().trim().isEmpty()?"":"\nPeople: "+people.getText().toString().trim())+(topics.getText().toString().trim().isEmpty()?"":"\nTopics: "+topics.getText().toString().trim());
            store.append(z.toLocalDate(),NoteFormat.entryHeader(z)+(decision.isChecked()?"Decision: ":"")+s+extra);dialog.dismiss();captureStatus="Saved • "+NoteStore.timestamp(z);showCapture();}catch(Exception ex){fail(ex);}}));showDialog(dialog);e.requestFocus();
    }
    void recordUi(boolean active){if(mic==null)return;mic.setImageResource(active?R.drawable.ic_stop:R.drawable.ic_mic);mic.setBackground(bg(active?0xffe99db1:ACCENT,80));mic.setContentDescription(active?"Stop recording":"Start voice recording");if(status!=null)status.setText(active?"Recording • tap to stop":captureStatus);}
    void startRecording(){
        if(busy||importing){toast("Solus is briefly saving or importing");return;}if(!ensureFolder())return;
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC);return;}
        try{if(player!=null){player.release();player=null;}recordTime=ZonedDateTime.now();File pending=new File(getFilesDir(),"pending");pending.mkdirs();recording=new File(pending,recordTime.toInstant().toEpochMilli()+".wav");
            try(FileOutputStream o=new FileOutputStream(new File(recording.getPath()+".time"))){o.write(recordTime.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));}
            recorder=new WavRecorder();recorder.start(recording);recordUi(true);
        }catch(Exception e){recorder=null;fail(e);}
    }
    void stopRecording(){
        if(recorder==null)return;
        final WavRecorder r=recorder;final ZonedDateTime t=recordTime;final File f=recording;recorder=null;busy=true;captureStatus="Saving recording…";recordUi(false);
        io.execute(()->{try{r.stop();saveRecording(f,t);}catch(Exception e){captureStatus="Recording retained for recovery";main.post(()->fail(e));}finally{busy=false;main.post(()->{if("capture".equals(screen)&&status!=null)status.setText(captureStatus);if(!background&&!lockPending&&store.ready())resetAutoLock(false);});}});
    }
    String captureKey(ZonedDateTime t){return Long.toString(t.toInstant().toEpochMilli());}
    void saveRecording(File file,ZonedDateTime z)throws Exception{
        if(!file.exists()||file.length()<=44)throw new IOException("No valid recording to recover");
        String key=captureKey(z), existing=store.readDate(z.toLocalDate());String tag="<!-- voice:"+key+" -->";
        String name=null;
        if(existing.contains(tag)){Matcher m=Pattern.compile(Pattern.quote(tag)+"\\r?\\n\\[Audio\\]\\(\\.\\./Audio/[^/]+/([^\\)]+)\\)").matcher(existing);if(m.find())name=m.group(1);}
        if(name==null||!store.recordings(z.toLocalDate()).contains(name)){
            name=store.addAudio(file,z);
            final String savedName=name;
            store.updateDate(z.toLocalDate(),raw->{
                String link=NoteFormat.audioLink(z.toLocalDate(),savedName);
                if(raw.contains(link))return raw;
                return NoteFormat.append(raw,NoteFormat.header(z)+tag+"\n"+link+"\n\n"+NoteFormat.PENDING);
            });
        }
        captureStatus="Audio saved • "+NoteStore.timestamp(z);main.post(()->{if("capture".equals(screen)&&status!=null)status.setText(captureStatus);});
        // Archive the WAV and durable queue item before discarding the staged copy.
        if(NoteFormat.needsTranscript(store.readDate(z.toLocalDate()),z.toLocalDate(),name)){
            TranscriptionQueue.enqueue(this,z.toLocalDate(),name);
            captureStatus="Audio saved • transcription queued";
        }else captureStatus="Already saved • "+NoteStore.timestamp(z);
        file.delete();new File(file.getPath()+".time").delete();
    }
    void replaceTranscript(LocalDate day,String name,String transcript)throws IOException {
        if(transcript.trim().isEmpty())throw new IOException("No speech detected");
        store.updateDate(day,raw->NoteFormat.insertTranscript(raw,day,name,transcript));
    }

    void showNotes(String filter){
        base("notes","Notes",true);
        EditText search=input("Find a date or keyword",filter,false);add(body,search);gap(body,14);
        LinearLayout list=col();add(body,list);Runnable update=()->populateNotes(list,search.getText().toString());update.run();
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int st,int b,int c){update.run();}public void afterTextChanged(Editable e){}});
    }
    void populateNotes(LinearLayout list,String filter){
        list.removeAllViews();
        if(!store.ready()){add(list,accentButton("Choose notes folder",this::chooseFolder));return;}
        try{
            add(list,accentButton("Open today's note",()->showTimeline(LocalDate.now())));gap(list,14);
            TreeSet<LocalDate> dates=new TreeSet<>(Comparator.reverseOrder());
            dates.addAll(store.recordedDays());
            for(NoteStore.Entry entry:store.notes())try{dates.add(LocalDate.parse(entry.name.substring(0,10)));}catch(Exception ignored){}
            int count=0;for(LocalDate date:dates){
                if(!filter.trim().isEmpty()&&!date.toString().contains(filter)&&!store.readDate(date).toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT)))continue;
                LinearLayout card=col();card.setBackground(bg(PANEL,14));pad(card,15);
                add(card,title(date.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy")),16));
                add(card,text(date+".md",13,MUTED));card.setOnClickListener(v->showTimeline(date));add(list,card);gap(list,9);count++;
            }
            if(count==0)add(list,text("No matching notes.",14,MUTED));
        }catch(Exception e){add(list,text(e.getMessage(),14,MUTED));}
    }
    void openNote(LocalDate day){
        if(recorder!=null||busy||TranscriptionQueue.running()){toast("Wait for capture or transcription to finish before editing raw notes");return;}if(!flushEdit())return;
        try{
            String original=store.readDate(day);base("editor",day.toString(),false);editDate=day;editBase=original;editTree=store.activeTree();editDirty=false;
            add(body,text(day.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy")),14,MUTED));gap(body,12);
            editor=input("Your memories",original,true);editor.setMinLines(12);add(body,editor);
            editor.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int st,int b,int c){if(updatingEditor)return;editDirty=true;if(autosave!=null)main.removeCallbacks(autosave);autosave=()->flushEdit();main.postDelayed(autosave,800);}public void afterTextChanged(Editable e){}});
            gap(body,12);add(body,accentButton("Save note",()->{if(flushEdit())toast("Saved");}));
            gap(body,8);if(day.equals(LocalDate.now()))add(body,button("Done for today",()->{if(flushEdit()){HomeMonitor.done(this);toast("Daily reflection complete");}}));
            gap(body,8);add(body,button("Back to timeline",()->showTimeline(day)));
            gap(body,12);add(body,button("Delete note",()->{if(busy||TranscriptionQueue.running()){toast("Wait for transcription to finish");return;}new AlertDialog.Builder(this).setTitle("Delete this note?").setMessage("The Markdown file will be deleted. Original audio recordings will remain.").setNegativeButton("Cancel",null).setPositiveButton("Delete",(a,b)->{try{if(autosave!=null)main.removeCallbacks(autosave);store.deleteDate(day);editDirty=false;showNotes("");}catch(Exception ex){fail(ex);}}).show();}));
        }catch(Exception ex){fail(ex);}
    }
    boolean flushEdit(){
        if(autosave!=null){main.removeCallbacks(autosave);autosave=null;}
        if(!editDirty||editDate==null||editor==null)return true;
        String changed=editor.getText().toString();
        try{if(!store.saveDateIfUnchanged(editTree,editDate,editBase,changed)){toast("Note changed on disk. Your unsaved text is kept on screen; copy it before reopening.");return false;}editBase=changed;editDirty=false;return true;}
        catch(Exception ex){fail(ex);return false;}
    }
    void play(LocalDate d,String filename){
        try{if(player!=null){player.release();player=null;}File temp=File.createTempFile("play-",".wav",getCacheDir());try{store.copyAudioTo(d,filename,temp);player=new MediaPlayer();try(FileInputStream in=new FileInputStream(temp)){player.setDataSource(in.getFD());}}finally{temp.delete();}player.setOnCompletionListener(p->{p.release();if(player==p)player=null;});player.prepare();player.start();toast("Playing voice memo");}catch(Exception e){fail(e);}
    }
    void transcribeSaved(LocalDate day,String filename){transcribeBatch(day,Collections.singletonList(filename));}
    void transcribeBatch(LocalDate day,List<String> filenames){
        if(!ensureFolder()||busy||importing||!flushEdit())return;
        try{
            int queued=0;for(String filename:filenames){
                if(!NoteFormat.needsTranscript(store.readDate(day),day,filename))continue;
                TranscriptionQueue.enqueue(this,day,filename);queued++;
            }
            toast(queued+" recording(s) queued"+(!modelFiles[1].isFile()?"; import Whisper to start":""));
        }catch(Exception e){fail(e);}
    }
    void showTimeline(LocalDate day){
        if(recorder!=null||busy){toast("Wait for recording to save");return;}if(!flushEdit())return;
        try{
            String raw=store.readDate(day);List<MemoryCatalog.Record> records=new ArrayList<>(MemoryCatalog.parse(day,raw));
            List<String> files=store.recordings(day),missing=new ArrayList<>();Set<String> linked=new HashSet<>();
            for(MemoryCatalog.Record r:records)if(!r.audio.isEmpty())linked.add(r.audio);
            for(String name:files){
                if(NoteFormat.needsTranscript(raw,day,name))missing.add(name);
                if(!linked.contains(name))records.add(new MemoryCatalog.Record(day,NoteFormat.audioHeader(day,name).replace("## ","").trim(),name,NoteFormat.PENDING));
            }
            records.sort(Comparator.comparing(r->r.time));
            base("timeline",day.toString(),false);
            add(body,text(day.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy")),14,MUTED));gap(body,12);
            queueLabel=text(TranscriptionQueue.label(this),13,MUTED);add(body,queueLabel);
            LinearLayout actions=row();TextView edit=button("Edit Markdown",()->openNote(day));TextView refresh=button("Refresh",()->showTimeline(day));
            actions.addView(edit,new LinearLayout.LayoutParams(0,-2,1));actions.addView(refresh,new LinearLayout.LayoutParams(0,-2,1));add(body,actions);gap(body,8);
            add(body,button("Summarize this day",()->summarize(day,false)));gap(body,8);
            if(!missing.isEmpty()){add(body,accentButton("Recover "+missing.size()+" missing transcription(s)",()->transcribeBatch(day,missing)));gap(body,8);}
            if(day.equals(LocalDate.now())){add(body,button("Done for today",()->{HomeMonitor.done(this);toast("Daily reflection complete");}));gap(body,12);}
            if(records.isEmpty())detail("No memories recorded for this day.");
            for(MemoryCatalog.Record r:records){
                LinearLayout card=col();card.setBackground(bg(PANEL,14));pad(card,15);
                add(card,title(r.time.isEmpty()?"Untimed note":r.time,18));gap(card,6);
                String entry=r.text.isEmpty()?"Transcription pending":r.text;
                TextView message=text(entry,16,FG);message.setTextIsSelectable(true);add(card,message);
                if(!r.autoTags.isEmpty()){gap(card,6);add(card,text("Suggested tags: "+String.join(" · ",r.autoTags),13,ACCENT));}
                if(!r.topics.isEmpty()){gap(card,4);add(card,text("Your tags: "+String.join(" · ",r.topics),13,MUTED));}
                if(r.edit!=null){
                    gap(card,10);add(card,button(r.audio.isEmpty()?"Edit entry":"Edit transcript",()->editEntry(day,raw,r)));
                }
                if(!r.audio.isEmpty()){
                    gap(card,10);if(files.contains(r.audio)){
                        add(card,button("Play recording",()->play(day,r.audio)));
                        if(missing.contains(r.audio)){gap(card,5);add(card,button("Transcribe",()->transcribeSaved(day,r.audio)));}
                    }else add(card,text("Original audio unavailable",13,MUTED));
                }
                add(body,card);gap(body,10);
            }
        }catch(Exception e){fail(e);}
    }
    void editEntry(LocalDate day,String baseline,MemoryCatalog.Record record){
        if(!ensureFolder()||record.edit==null||!flushEdit())return;
        final String tree=store.activeTree();
        LinearLayout panel=col();pad(panel,16);
        EditText field=input("Entry text",record.edit.editable.startsWith(NoteFormat.PENDING)?record.edit.editable.substring(NoteFormat.PENDING.length()).trim():record.edit.editable,true);
        field.setMinLines(5);field.setMaxLines(14);add(panel,field);
        add(panel,text("The timestamp and original recording are retained. Add a Tags: line with comma-separated labels (e.g. book-idea, worldbuilding).",13,MUTED));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(record.audio.isEmpty()?"Edit entry":"Correct transcript")
            .setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();
        dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
            final String corrected=field.getText().toString();
            try{
                store.updateForTree(tree,day,current->NoteEdits.replace(current,baseline,record.edit,corrected));
                dialog.dismiss();toast("Correction saved");showTimeline(day);
            }catch(IOException e){field.setError(e.getMessage());}
            catch(Exception e){fail(e);}
        }));
        showDialog(dialog);
    }
    void showIndex(){showIndex(false);}
    void showIndex(boolean rebuild){
        if(!ensureFolder()||!flushEdit())return;
        base("index","Memory index",false);detail(rebuild?"Rebuilding encrypted index…":"Loading encrypted index…");final long epoch=VaultSession.epoch();
        analysisIO.execute(()->{
            try{MemoryCatalog catalog=store.catalog(rebuild);main.post(()->{if(!disposed&&!lockPending&&store.ready()&&epoch==VaultSession.epoch()&&"index".equals(screen))renderIndex(catalog);});}
            catch(Exception e){main.post(()->fail(e));}
        });
    }
    void renderIndex(MemoryCatalog catalog){
        base("index","Memory index",false);
        detail("Dates, keywords and suggested topics are indexed automatically. Add @person, #topic, People: or Topics: to label memories. Suggested tags are computed from text, not written into your journal.");
        add(body,button("Rebuild index",()->showIndex(true)));gap(body,12);
        section("People");if(catalog.people.isEmpty())detail("No explicit people tags yet.");
        for(Map.Entry<String,List<MemoryCatalog.Record>> e:catalog.people.entrySet())
            add(body,button(e.getKey()+" · "+e.getValue().size(),()->showIndexRecords(e.getKey(),e.getValue())));
        section("Topics");if(catalog.topics.isEmpty())detail("No explicit topics yet.");
        for(Map.Entry<String,List<MemoryCatalog.Record>> e:catalog.topics.entrySet())
            add(body,button(e.getKey()+" · "+e.getValue().size(),()->showIndexRecords(e.getKey(),e.getValue())));
        section("Suggested topics");if(catalog.automatic.isEmpty())detail("No automatically detected topics yet.");
        for(Map.Entry<String,List<MemoryCatalog.Record>> e:catalog.automatic.entrySet())
            add(body,button(e.getKey()+" · "+e.getValue().size(),()->showIndexRecords(e.getKey(),e.getValue())));
        section("Possible decisions");if(catalog.decisions.isEmpty())detail("No entries marked as decisions or using decision language.");
        else add(body,button("Review "+catalog.decisions.size()+" entries",()->showIndexRecords("Possible decisions",catalog.decisions)));
    }
    void showIndexRecords(String heading,List<MemoryCatalog.Record> matches){showIndexRecords(heading,matches,0);}
    void showIndexRecords(String heading,List<MemoryCatalog.Record> matches,int page){
        if(!store.ready()){showGate();return;}
        base("index-results",heading,false);ArrayList<MemoryCatalog.Record> sorted=new ArrayList<>(matches);
        sorted.sort(Comparator.comparing((MemoryCatalog.Record r)->r.day).thenComparing(r->r.time).reversed());
        int from=Math.min(sorted.size(),page*20),to=Math.min(sorted.size(),from+20);
        detail(sorted.size()+" matching entries · "+(from+1)+"–"+to);
        for(MemoryCatalog.Record r:sorted.subList(from,to)){
            add(body,button(r.day+" "+r.time,()->showTimeline(r.day)));gap(body,4);
            TextView excerpt=text(r.text,15,FG);excerpt.setTextIsSelectable(true);add(body,excerpt);gap(body,12);
        }
        if(page>0)add(body,button("Previous 20",()->showIndexRecords(heading,matches,page-1)));
        if(to<sorted.size())add(body,button("Next 20",()->showIndexRecords(heading,matches,page+1)));
        add(body,button("Back to index",this::showIndex));
    }
    void summarize(LocalDate day,boolean week){
        if(!ensureFolder()||memoryWorking||importing||!flushEdit())return;
        memorySourcePage=0;memoryWorking=true;memoryQuestion="";memoryAnswer="Preparing "+(week?"weekly":"daily")+" summary…";memoryHits=new ArrayList<>();showMemory();
        final String tree=store.prefs.getString("tree","");final long epoch=VaultSession.epoch();
        analysisIO.execute(()->{
            String answer;List<MemoryIndex.Hit> hits=new ArrayList<>();
            try{
                MemoryCatalog catalog=store.catalog();File model=modelFiles[0];
                SummaryEngine.Generate gen=NativeAI.LLM&&model.exists()?p->NativeAI.ask(model.getAbsolutePath(),p):null;
                String modelId=model.length()+":"+model.lastModified();
                SummaryEngine.Cache cache=new SummaryEngine.Cache(){
                    public String get(String name,String fp)throws Exception{if(epoch!=VaultSession.epoch())throw new IOException("Vault locked");return store.readSummary(name,fp);}
                    public void put(String name,String fp,String text)throws Exception{if(epoch!=VaultSession.epoch())throw new IOException("Vault locked");store.writeSummary(tree,name,fp,text);}
                };
                SummaryEngine.Result result=week?SummaryEngine.weekly(catalog,day,modelId,cache,gen):SummaryEngine.daily(catalog,day,modelId,cache,gen);
                answer=result.heading+"\n\n"+(gen!=null&&!result.sources.isEmpty()?"AI-generated • verify original notes"+(result.cached?" • saved summary":"")+"\n\n":"")+result.text;
                for(LocalDate d:result.sources)hits.add(new MemoryIndex.Hit(d,MemoryCatalog.text(catalog.dates.get(d),"",false)));
            }catch(Exception e){answer="Couldn't generate summary: "+e.getMessage();}
            final String finalAnswer=answer;final List<MemoryIndex.Hit> finalHits=hits;
            main.post(()->{memoryWorking=false;if(disposed||lockPending||!store.ready()||epoch!=VaultSession.epoch())return;memoryAnswer=finalAnswer;memoryHits=finalHits;if("memory".equals(screen))showMemory();});
        });
    }
    void showMemory(){
        if(!ensureFolder())return;
        base("memory","Memory",true);detail("Ask about your own notes. Solus only uses dated personal records and always shows the sources.");
        EditText question=input("Ask about your memories…",memoryQuestion,true);question.setMinLines(2);add(body,question);gap(body,10);
        add(body,accentButton(memoryWorking?"Thinking…":"Ask Solus",()->ask(question.getText().toString().trim())));
        gap(body,12);add(body,button("Daily summary · today",()->summarize(LocalDate.now(),false)));gap(body,7);
        add(body,button("Weekly summary · last week",()->summarize(SummaryEngine.previousWeekStart(LocalDate.now()),true)));gap(body,7);
        add(body,button("Browse memory index",this::showIndex));gap(body,8);
        gap(body,15);LinearLayout shortcutHeader=row();shortcutHeader.addView(title("Shortcuts",17),new LinearLayout.LayoutParams(0,-2,1));
        String[] configured;boolean failed=false;
        try{configured=store.readShortcuts();}catch(Exception e){configured=MemoryShortcuts.defaults();failed=true;}
        final String[] prompts=configured;final boolean readFailed=failed;
        TextView editShortcuts=button("Edit shortcuts",()->{
            if(memoryWorking||!ensureFolder())return;
            editMemoryShortcuts(prompts,readFailed,question.getText().toString());
        });editShortcuts.setTextSize(13);editShortcuts.setEnabled(!memoryWorking);shortcutHeader.addView(editShortcuts);add(body,shortcutHeader);gap(body,8);
        if(readFailed)detail("Saved shortcuts could not be read. Showing defaults; edit and save to replace them.");
        for(String prompt:prompts){
            TextView shortcut=button(prompt,()->ask(prompt));shortcut.setMaxLines(3);shortcut.setEllipsize(TextUtils.TruncateAt.END);
            shortcut.setContentDescription(prompt);shortcut.setEnabled(!memoryWorking);add(body,shortcut);gap(body,7);
        }
        if(!modelFiles[0].exists()){gap(body,10);detail("No language model imported. Date and keyword retrieval works without AI; import Qwen3 in Settings for summaries.");}
        if(!memoryAnswer.isEmpty()){section("Answer");TextView result=text(memoryAnswer,16,FG);result.setTextIsSelectable(true);add(body,result);}
        if(!memoryHits.isEmpty()){
            section("Source notes");
            int pages=(memoryHits.size()+19)/20;memorySourcePage=Math.max(0,Math.min(memorySourcePage,pages-1));
            int from=memorySourcePage*20,to=Math.min(memoryHits.size(),from+20);
            detail(memoryHits.size()+" source candidates · "+(from+1)+"–"+to);
            for(MemoryIndex.Hit h:memoryHits.subList(from,to)){
                add(body,button(h.label()+"  ›",()->showTimeline(h.day)));gap(body,7);
                TextView excerpt=text(h.text,13,MUTED);excerpt.setMaxLines(5);add(body,excerpt);gap(body,12);
            }
            if(memorySourcePage>0)add(body,button("Previous 20 sources",()->{memorySourcePage--;showMemory();}));
            if(to<memoryHits.size())add(body,button("Next 20 sources",()->{memorySourcePage++;showMemory();}));
        }
    }
    void editMemoryShortcuts(String[] prompts,boolean readFailed,String draft){
        if(!ensureFolder()||memoryWorking)return;
        final String tree=store.activeTree();final long epoch=VaultSession.epoch();
        LinearLayout form=col();pad(form,18);
        if(readFailed){add(form,text("The saved shortcuts could not be read. Saving will replace them.",14,MUTED));gap(form,10);}
        EditText[] fields=new EditText[MemoryShortcuts.COUNT];
        for(int i=0;i<fields.length;i++){
            add(form,title("Shortcut "+(i+1),15));gap(form,5);
            EditText e=input("Question to ask Solus",prompts[i],true);e.setMinLines(2);e.setMaxLines(4);
            e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MemoryShortcuts.MAX_CHARS)});
            fields[i]=e;add(form,e);gap(form,12);
        }
        ScrollView container=new ScrollView(this);container.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Edit shortcuts").setView(container)
            .setNegativeButton("Cancel",null).setNeutralButton("Restore defaults",null).setPositiveButton("Save",null).create();
        dialog.setOnShowListener(v->{
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(b->{
                String[] defaults=MemoryShortcuts.defaults();
                for(int i=0;i<fields.length;i++){fields[i].setError(null);fields[i].setText(defaults[i]);}
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
                String[] edited=new String[fields.length];
                for(int i=0;i<fields.length;i++){
                    edited[i]=fields[i].getText().toString().trim();
                    if(edited[i].isEmpty()){fields[i].setError("Enter a question");fields[i].requestFocus();return;}
                }
                try{
                    store.saveShortcuts(tree,epoch,edited);dialog.dismiss();memoryQuestion=draft;showMemory();toast("Shortcuts saved");
                }catch(Exception ex){fail(ex);}
            });
        });showDialog(dialog);
    }
    void ask(String q){
        if(q.isEmpty()){toast("Enter a question");return;}
        if(!ensureFolder()||memoryWorking||busy||importing)return;hideKeyboard();memorySourcePage=0;memoryQuestion=q;memoryWorking=true;memoryAnswer="Looking up your notes…";memoryHits=new ArrayList<>();showMemory();
        final long epoch=VaultSession.epoch();analysisIO.execute(()->{
            String answer;List<MemoryIndex.Hit> hits=new ArrayList<>();
            try{
                ZonedDateTime now=ZonedDateTime.now();MemoryIndex.SearchResult search=MemoryIndex.search(store.catalog(),q,now.toLocalDate());hits=search.hits;
                if(search.needsSubject)answer="Specify a topic, person, keyword or date to search. Solus will not search your entire archive without a subject.";
                else if(hits.isEmpty())answer=search.indexed?"No indexed entries matched your question. Try another keyword or add a tag to a note.":"No personal notes were found in that date range.";
                else if(!NativeAI.LLM||!modelFiles[0].exists()){
                    answer=search.total+(search.indexed?" indexed entry candidates":" dated sources")+". No AI model is loaded; browse the matching sources below.";
                }else if(search.topic){
                    List<List<MemoryIndex.Hit>> batches=MemoryIndex.batches(hits,4400);
                    // Bound work per request; all candidates remain browsable even when inference is capped.
                    int reviewed=0,processed=0;boolean clipped=false,failed=false;
                    int limit=Math.min(16,batches.size());LinkedHashSet<String> results=new LinkedHashSet<>();
                    for(int i=0;i<limit;i++){
                        if(epoch!=VaultSession.epoch()||!store.ready())break;
                        final int batch=i+1;
                        main.post(()->{if(!disposed&&!lockPending&&epoch==VaultSession.epoch()&&"memory".equals(screen)){memoryAnswer="Reviewing matching entries — batch "+batch+" of "+limit+"…";showMemory();}});
                        List<MemoryIndex.Hit> group=batches.get(i);
                        String part;
                        try{part=NativeAI.ask(modelFiles[0].getAbsolutePath(),MemoryIndex.topicPrompt(q,group,now)).trim();}
                        catch(Exception e){failed=true;break;}
                        if(part.isEmpty()||part.startsWith("Error:")||part.startsWith("[Error")){failed=true;break;}
                        for(MemoryIndex.Hit h:group)clipped|=h.clipped;
                        if(!part.equalsIgnoreCase("No relevant items in this batch."))results.add(part);
                        reviewed+=group.size();processed++;
                    }
                    String coverage="AI reviewed "+reviewed+" of "+search.total+" indexed entries ("+processed+" of "+batches.size()+" batches). Topic matching is approximate.";
                    if(reviewed<search.total||failed||clipped)coverage+=" Coverage is incomplete: some entries were not reviewed in full. All matching source candidates remain below.";
                    answer=coverage+"\n\n"+(results.isEmpty()?"No relevant items were returned by the model.":String.join("\n\n",results));
                }else{
                    String prompt=MemoryIndex.prompt(q,hits,now);answer=NativeAI.ask(modelFiles[0].getAbsolutePath(),prompt).trim();if(answer.isEmpty())answer="The model did not produce an answer. Please review the source notes.";
                    if(search.indexed)answer+="\n\nKeyword/topic index: "+search.total+" matching "+(search.total==1?"entry":"entries")+"; "+hits.size()+" sent to the model.";
                    else if(search.total>hits.size())answer+="\n\nReviewed "+hits.size()+" of "+search.total+" matching dated sources.";
                }
            }catch(Exception e){answer="Couldn't complete the request: "+e.getMessage()+"\nThe source notes are still your most reliable record.";}
            List<MemoryIndex.Hit> finalHits=hits;String finalAnswer=answer;
            main.post(()->{if(disposed||lockPending||!store.ready()||epoch!=VaultSession.epoch()){memoryWorking=false;return;}memoryAnswer=finalAnswer;memoryHits=finalHits;memoryWorking=false;if("memory".equals(screen))showMemory();});
        });
    }

    void showReminders(){
        base("reminders","Reminders",true);
        add(body,accentButton("+ New reminder",()->reminderDialog(null)));gap(body,12);
        if(!Reminders.notifications(this)){detail("Notifications are blocked. Enable them to receive reminders.");
            add(body,button("Enable notifications",this::askNotificationPermission));gap(body,8);}
        if(!Reminders.exact(this)){detail("Time alarms may be delayed by Android. Allow precise alarms if you want them closer to the scheduled time.");
            if(Build.VERSION.SDK_INT>=31){add(body,button("Allow precise alarms",()->{
                try{startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+getPackageName())));}
                catch(Exception e){fail(e);}
            }));gap(body,8);}}
        if(Reminders.hasLocationRule(this)){
            String current=HomeMonitor.ssid(this);detail("Wi-Fi location monitoring: "+(HomeMonitor.running?"active":"not running")+(current.isEmpty()?"":" · "+current));
            add(body,button("Enable location monitoring",this::startMonitoring));gap(body,8);
            if(Build.VERSION.SDK_INT>=29&&checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)!=PackageManager.PERMISSION_GRANTED){
                detail("For location checks after Solus closes or restarts, optionally allow location access all the time. Location detection uses Wi-Fi names only.");
                add(body,button("Background Wi-Fi permission",()->startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())))));gap(body,8);
            }
        }
        add(body,button("Manage Wi-Fi locations",()->navigate("settings")));gap(body,12);
        List<Reminders.Rule> rules=Reminders.list(this);
        if(rules.isEmpty()){detail("No reminders set. Add a time, arrival, or departure reminder.");return;}
        for(Reminders.Rule r:rules){
            LinearLayout card=col();card.setBackground(bg(PANEL,14));pad(card,15);
            Switch enabled=new Switch(this);enabled.setText(r.title);enabled.setTextColor(FG);enabled.setTextSize(17);enabled.setChecked(r.enabled);add(card,enabled);
            enabled.setOnCheckedChangeListener((b,on)->{
                if(on&&Reminders.TIME.equals(r.trigger)&&!r.once.isEmpty()){
                    long at=ReminderPlan.at(LocalDate.parse(r.once),r.minute,ZoneId.systemDefault()).toInstant().toEpochMilli();
                    if(at<=System.currentTimeMillis()){toast("Edit this one-time reminder to choose a future date and time.");showReminders();return;}
                }
                try{r.enabled=on;Reminders.upsert(this,r);afterReminderChange(on&&!Reminders.TIME.equals(r.trigger));showReminders();}catch(Exception ex){fail(ex);}
            });
            add(card,text(Reminders.when(this,r),14,MUTED));gap(card,5);
            if(!r.message.isEmpty())add(card,text(r.message,15,FG));
            if(r.enabled&&Reminders.TIME.equals(r.trigger)&&r.due>0){
                String next=Instant.ofEpochMilli(r.due).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE, MMM d · HH:mm"));
                add(card,text("Next: "+next,13,ACCENT));
            }
            if(r.lastFired>0)add(card,text(r.result+" · "+Instant.ofEpochMilli(r.lastFired).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, HH:mm")),12,MUTED));
            gap(card,6);LinearLayout actions=row();TextView edit=button("Edit",()->reminderDialog(r));
            TextView remove=button("Delete",()->new AlertDialog.Builder(this).setTitle("Delete reminder?").setMessage(r.title).setNegativeButton("Cancel",null).setPositiveButton("Delete",(x,y)->{
                try{Reminders.delete(this,r.id);afterReminderChange(false);showReminders();}catch(Exception e){fail(e);}
            }).show());
            actions.addView(edit,new LinearLayout.LayoutParams(0,-2,1));actions.addView(remove,new LinearLayout.LayoutParams(0,-2,1));add(card,actions);add(body,card);gap(body,10);
        }
    }
    void askNotificationPermission(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFY);
        else startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName()));
    }
    void afterReminderChange(boolean requestLocation){
        HomeMonitor.updateJob(this);
        if(!HomeMonitor.shouldRun(this)){stopService(new Intent(this,HomeMonitor.class));Reminders.resetBaseline(this);}
        else if(requestLocation||checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)startMonitoring();
        if(!Reminders.notifications(this)&&!requestLocation&&(Reminders.hasTimeRule(this)||HomeMonitor.shouldRun(this)))askNotificationPermission();
    }
    void reminderDialog(Reminders.Rule existing){
        final Reminders.Rule rule=existing==null?new Reminders.Rule():existing;
        LinearLayout panel=col();panel.setPadding(dp(16),0,dp(16),dp(12));ScrollView form=new ScrollView(this);form.addView(panel);
        EditText name=input("Reminder title",rule.title,false);add(panel,name);gap(panel,8);
        EditText message=input("Optional message",rule.message,true);message.setMinLines(2);add(panel,message);gap(panel,10);
        add(panel,text("Trigger",14,MUTED));Spinner trigger=new Spinner(this);
        ArrayAdapter<String> triggerAdapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"At a specific time","When I enter a location","When I leave a location"});
        triggerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);trigger.setAdapter(triggerAdapter);
        trigger.setSelection(Reminders.ENTER.equals(rule.trigger)?1:Reminders.LEAVE.equals(rule.trigger)?2:0);add(panel,trigger);
        LinearLayout timing=col(),where=col();add(panel,timing);add(panel,where);
        final int[] minute={rule.minute};final LocalDate[] day={rule.once.isEmpty()?LocalDate.now():LocalDate.parse(rule.once)};
        TextView timeButton=button("Time · "+String.format(Locale.ROOT,"%02d:%02d",minute[0]/60,minute[0]%60),()->{});
        timeButton.setOnClickListener(v->new TimePickerDialog(this,(picker,h,m)->{minute[0]=h*60+m;timeButton.setText(String.format(Locale.ROOT,"Time · %02d:%02d",h,m));},minute[0]/60,minute[0]%60,true).show());
        gap(timing,10);add(timing,timeButton);
        Switch once=new Switch(this);once.setText("One-time reminder");once.setTextColor(FG);once.setChecked(!rule.once.isEmpty());add(timing,once);
        TextView dateButton=button("Date · "+day[0],()->{});
        dateButton.setOnClickListener(v->new DatePickerDialog(this,(picker,y,m,d)->{day[0]=LocalDate.of(y,m+1,d);dateButton.setText("Date · "+day[0]);},day[0].getYear(),day[0].getMonthValue()-1,day[0].getDayOfMonth()).show());
        add(timing,dateButton);
        gap(where,8);add(where,text("Wi-Fi location",14,MUTED));
        Spinner places=new Spinner(this);ArrayList<String> ids=new ArrayList<>(),names=new ArrayList<>();
        JSONArray locations=HomeMonitor.locations(this);int selected=-1;
        for(int i=0;i<locations.length();i++){JSONObject o=locations.optJSONObject(i);if(o==null)continue;
            if(!o.optBoolean("enabled",true)&&!o.optString("id").equals(rule.location))continue;
            ids.add(o.optString("id"));names.add(o.optString("name")+(o.optBoolean("enabled",true)?"":" (disabled)"));
            if(o.optString("id").equals(rule.location))selected=ids.size()-1;
        }
        if(ids.isEmpty()){ids.add("");names.add("No enabled location — create one in Settings");}
        ArrayAdapter<String> locationAdapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,names);
        locationAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);places.setAdapter(locationAdapter);
        if(selected>=0)places.setSelection(selected);add(where,places);
        add(where,text("Entry and exit mean joining or leaving a configured Wi-Fi network, not crossing a GPS boundary.",13,MUTED));
        LinearLayout repeat=col();gap(panel,10);add(repeat,text("Repeat on",14,MUTED));
        CheckBox[] weekdays=new CheckBox[7];String[] dayNames={"Mon","Tue","Wed","Thu","Fri","Sat","Sun"};
        for(int row=0;row<2;row++){LinearLayout line=row();for(int i=row*4;i<Math.min(7,row*4+4);i++){
            CheckBox cb=new CheckBox(this);cb.setText(dayNames[i]);cb.setTextColor(FG);cb.setTextSize(13);cb.setChecked((rule.days&(1<<i))!=0);weekdays[i]=cb;
            line.addView(cb,new LinearLayout.LayoutParams(0,-2,1));
        }add(repeat,line);}add(panel,repeat);
        Switch active=new Switch(this);active.setText("Enabled");active.setTextColor(FG);active.setChecked(rule.enabled);add(panel,active);
        Runnable visibility=()->{
            boolean timed=trigger.getSelectedItemPosition()==0;
            timing.setVisibility(timed?View.VISIBLE:View.GONE);where.setVisibility(timed?View.GONE:View.VISIBLE);
            dateButton.setVisibility(timed&&once.isChecked()?View.VISIBLE:View.GONE);
            repeat.setVisibility(timed&&once.isChecked()?View.GONE:View.VISIBLE);
        };
        trigger.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int pos,long id){visibility.run();}public void onNothingSelected(AdapterView<?> p){}});once.setOnCheckedChangeListener((b,on)->visibility.run());visibility.run();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(existing==null?"New reminder":"Edit reminder").setView(form).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();
        dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
            String title=name.getText().toString().trim();if(title.isEmpty()){name.setError("Enter a title");return;}
            int type=trigger.getSelectedItemPosition();boolean timed=type==0, single=timed&&once.isChecked();
            int mask=0;for(int i=0;i<7;i++)if(weekdays[i].isChecked())mask|=1<<i;
            if(!single&&mask==0){toast("Select at least one day");return;}
            String location=timed?"":ids.get(Math.max(0,places.getSelectedItemPosition()));
            JSONObject profile=Reminders.location(this,location);if(!timed&&(profile==null||!profile.optBoolean("enabled",true))){toast("Add or enable a location in Settings first.");return;}
            if(single&&active.isChecked()&&!ReminderPlan.at(day[0],minute[0],ZoneId.systemDefault()).toInstant().isAfter(Instant.now())){toast("Choose a future date and time");return;}
            try{
                // Edit a copy so cancel and validation failures never mutate saved state.
                Reminders.Rule updated=new Reminders.Rule(rule.json());updated.title=title;updated.message=message.getText().toString().trim();
                updated.trigger=timed?Reminders.TIME:type==1?Reminders.ENTER:Reminders.LEAVE;updated.location=location;updated.once=single?day[0].toString():"";
                updated.minute=minute[0];updated.days=single?ReminderPlan.ALL_DAYS:mask;updated.enabled=active.isChecked();
                Reminders.upsert(this,updated);dialog.dismiss();showReminders();afterReminderChange(updated.enabled&&!timed);
            }catch(Exception e){fail(e);}
        }));showDialog(dialog);
    }

    void chooseLockDelay(){
        if(!ensureFolder())return;
        int[] options=VaultLockTimer.OPTIONS;
        String[] labels=new String[options.length];for(int i=0;i<options.length;i++)labels[i]=VaultLockTimer.label(options[i]);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Require unlock after").setItems(labels,(d,i)->{
            if(!ensureFolder())return;
            if(!store.prefs.edit().putInt("vault_lock_minutes",options[i]).commit()){toast("Could not save lock setting");return;}
            resetAutoLock(false);showSettings();
        }).setNegativeButton("Cancel",null).create();showDialog(dialog);
    }
    void showSettings(){
        if(!ensureFolder())return;
        base("settings","Settings",false);
        add(body,accentButton("Manage reminders",this::showReminders));
        section("Storage");detail(store.ready()?"Folder access granted: "+Uri.decode(store.prefs.getString("tree","")):"Choose a local folder using Android's file picker.");
        add(body,button(store.ready()?"Change notes folder":"Choose notes folder",this::chooseFolder));gap(body,6);
        detail("Encrypted dated notes and voice memos stay in the selected directory. Selecting a different folder changes the active memory; it does not move your existing files.");
        File pendingDir=new File(getFilesDir(),"pending");File[] pending=pendingDir.listFiles((d,n)->n.endsWith(".wav"));
        if(pending!=null&&pending.length>0){add(body,button("Recover "+pending.length+" pending recording(s)",this::recover));gap(body,8);}
        File recoveryDir=new File(getFilesDir(),"recovery");File[] drafts=recoveryDir.listFiles((d,n)->n.matches("\\d{4}-\\d{2}-\\d{2}(\\.conflict-\\d+)?\\.md(\\.solus)?"));
        if(drafts!=null)for(File draft:drafts){gap(body,6);add(body,button("Recover draft "+draft.getName(),()->new AlertDialog.Builder(this).setTitle("Restore draft?").setMessage("This will replace the dated note in the current folder with the recovery copy. Make a copy of the existing note first if needed.").setNegativeButton("Cancel",null).setPositiveButton("Restore",(a,b)->{try{store.saveDate(LocalDate.parse(draft.getName().substring(0,10)),store.readDraft(draft));draft.delete();toast("Draft restored");showSettings();}catch(Exception e){fail(e);}}).show()));}
        section("Vault security");
        add(body,button("Auto-lock · "+VaultLockTimer.label(lockMinutes()),this::chooseLockDelay));gap(body,6);
        detail("Require unlock after inactivity or time away. Immediate mode locks on leaving the app. Manual lock and closing the app always clear the current answer.");
        add(body,button("Lock Solus",()->{if(flushEdit())lockVault();}));gap(body,8);
        add(body,button("Change vault password",this::changePassword));gap(body,8);
        try{byte[] m=VaultSession.meta(store.activeTree());if(VaultBiometric.supported(this)){
            boolean enabled=VaultBiometric.enabled(this,m);
            add(body,button(enabled?"Disable fingerprint unlock":"Enable fingerprint unlock",()->{
                try{if(enabled){VaultBiometric.disable(this,m);showSettings();}else enrollBiometric(m);}catch(Exception e){fail(e);}
            }));
        }}catch(Exception ignored){}
        detail("Your password protects the vault key. Changing it also disables the previous fingerprint unlock. Dates and filenames remain visible.");
        section("Privacy");
        Switch privacy=new Switch(this);privacy.setText("Hide notes from screenshots and recent-app previews");privacy.setTextColor(FG);
        privacy.setChecked(store.prefs.getBoolean("screen_privacy",true));
        privacy.setOnCheckedChangeListener((b,on)->{store.prefs.edit().putBoolean("screen_privacy",on).apply();applyPrivacy(getWindow());});
        add(body,privacy);detail("Notes and audio in your chosen folder are encrypted. Temporary app-private recording and processing files are protected by Android storage, not the vault password. Solus cannot guarantee that keyboards or a separate sync app keep your data local.");
        section("Desktop sync");
        String home=HomeMonitor.matching(this,HomeMonitor.ssid(this));
        detail(home.isEmpty()?"Home Wi-Fi not recognized. The companion should pause outside allowed networks.":"Home Wi-Fi recognized: "+home);
        detail("Sync the encrypted files and vault header using Syncthing-Fork. The desktop reader from older releases cannot read encrypted notes. Pair your desktop, restrict it to your home Wi-Fi networks, and disable relays, global discovery and NAT traversal. Solus has no Internet permission and does not monitor the companion's sync state.");
        add(body,button("Open Syncthing-Fork",()->{
            Intent launch=getPackageManager().getLaunchIntentForPackage("com.github.catfriend1.syncthingfork");
            if(launch!=null)startActivity(launch);else toast("Install Syncthing-Fork from F-Droid first");
        }));
        gap(body,8);add(body,button("Refresh Wi-Fi status",this::showSettings));
        section("Transcription queue");detail(TranscriptionQueue.label(this).isEmpty()?"No queued recordings":TranscriptionQueue.label(this));
        add(body,button("Resume queued transcriptions",()->{TranscriptionQueue.wake(this);toast(TranscriptionQueue.label(this));}));
        section("Offline models");
        detail("Qwen3 (GGUF) • "+(modelFiles[0].exists()?"Imported":"Not imported")+(NativeAI.LLM?"":" • Native runtime unavailable"));
        String llmHash=store.prefs.getString("model_sha256_0","");if(!llmHash.isEmpty())detail("Imported SHA-256: "+llmHash);
        add(body,button("Import language model",()->pickModel(LLM_MODEL)));gap(body,8);
        detail("Whisper English (.bin) • "+(modelFiles[1].exists()?"Imported":"Not imported")+(NativeAI.STT?"":" • Native runtime unavailable"));
        String sttHash=store.prefs.getString("model_sha256_1","");if(!sttHash.isEmpty())detail("Imported SHA-256: "+sttHash);
        add(body,button("Import speech model",()->pickModel(STT_MODEL)));
        gap(body,8);detail("Models are copied into private app storage and run only on your device. Import Qwen3 1.7B Q4_K_M and Whisper tiny.en or base.en. The APK has no Internet permission.");
        section("Saved locations");
        detail("Solus reads Wi-Fi network names to detect arrival. It never requests GPS coordinates or stores addresses.");
        JSONArray homes=HomeMonitor.locations(this);
        for(int i=0;i<homes.length();i++){
            JSONObject location=homes.optJSONObject(i);if(location==null)continue;final int idx=i;
            LinearLayout card=col();card.setBackground(bg(PANEL,16));pad(card,14);add(card,title(location.optString("name","Home"),18));
            JSONArray ssids=location.optJSONArray("ssids");StringBuilder names=new StringBuilder();if(ssids!=null)for(int j=0;j<ssids.length();j++){if(j>0)names.append(" · ");names.append(ssids.optString(j));}
            add(card,text(names.toString(),14,MUTED));Switch sw=new Switch(this);sw.setText("Enable location");sw.setTextColor(FG);sw.setChecked(location.optBoolean("enabled",true));sw.setOnCheckedChangeListener((b,is)->{
                try{location.put("enabled",is);HomeMonitor.saveLocations(this,homes);afterReminderChange(false);if(is)HomeMonitor.check(this,false);}catch(Exception e){fail(e);}
            });add(card,sw);gap(card,4);add(card,button("Edit location",()->locationDialog(idx)));add(body,card);gap(body,9);
        }
        add(body,accentButton("+ Add location",()->locationDialog(-1)));
        gap(body,10);Switch mon=new Switch(this);mon.setText("Daily reflection on arrival (optional)");mon.setTextColor(FG);mon.setChecked(store.prefs.getBoolean("monitor",false));mon.setOnCheckedChangeListener((b,checked)->{
            if(checked){store.prefs.edit().putBoolean("monitor",true).apply();startMonitoring();}
            else{store.prefs.edit().putBoolean("monitor",false).apply();if(!HomeMonitor.shouldRun(this))stopService(new Intent(this,HomeMonitor.class));HomeMonitor.updateJob(this);getSystemService(NotificationManager.class).cancel(HomeMonitor.REMINDER_ID);}
        });add(body,mon);
        gap(body,8);detail("Current network: "+(HomeMonitor.ssid(this).isEmpty()?"Unavailable (may require precise location permission)":HomeMonitor.ssid(this)));
        add(body,button("Allow background Wi-Fi detection",()->{
            if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},LOC);return;}
            if(Build.VERSION.SDK_INT>=29&&checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)!=PackageManager.PERMISSION_GRANTED){
                new AlertDialog.Builder(this).setTitle("Background Wi-Fi access").setMessage("Android treats Wi-Fi names as location-sensitive data. Allow location access all the time only if you want reminders while the app is not open. Solus does not collect GPS positions.").setPositiveButton("Open app settings",(a,b)->startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())))).setNegativeButton("Cancel",null).show();
            }else toast("Background access is already enabled");
        }));
        gap(body,6);detail("The monitor uses a low-priority ongoing notification. Android may delay background checks when battery optimization is active. The optional daily reflection fires once per day; custom location reminders fire on confirmed entry or exit.");
        section("About");detail("Solus Pocket 0.2.2 • offline-first\nPersonal notes only; language output may be inaccurate. Always check the cited notes.");
        add(body,button("Privacy details",()->{
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle("How Solus handles your data")
                .setMessage("Solus has no Internet permission, accounts, analytics or advertising. Audio is captured only when you start recording, and capture stops when you leave the app. Models run on your device. Notes, recordings and generated summaries are ordinary files in your chosen folder; other apps granted access or a sync provider may read or transfer them. Imported models, settings and pending work are in app-private storage. Wi-Fi names are used for optional location reminders, not GPS tracking. Notifications and alarm access are used for reminders. Android permissions can be revoked in Settings. To delete data, delete your chosen files using a file manager and clear Solus app storage; uninstalling alone does not delete the shared folder.")
                .setPositiveButton("Close",null).create();showDialog(dialog);
        }));
    }
    void startMonitoring(){
        if(!HomeMonitor.configured(this)){toast("Add an enabled Wi-Fi location first");return;}
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},LOC);return;
        }
        if(!Reminders.notifications(this)){askNotificationPermission();return;}
        HomeMonitor.updateJob(this);
        try{if(!HomeMonitor.running)startForegroundService(new Intent(this,HomeMonitor.class));else HomeMonitor.check(this,false);}
        catch(Exception e){toast("Location monitoring unavailable: "+e.getMessage());}
    }
    void locationDialog(int index){
        JSONArray homes=HomeMonitor.locations(this);JSONObject old=index>=0?homes.optJSONObject(index):null;
        String existing="";if(old!=null){JSONArray a=old.optJSONArray("ssids");if(a!=null){StringBuilder b=new StringBuilder();for(int j=0;j<a.length();j++){if(j>0)b.append("\n");b.append(a.optString(j));}existing=b.toString();}}
        final EditText name=input("Location name",old==null?"":old.optString("name"),false);
        final EditText ssids=input("Wi-Fi network names, one per line",existing,true);ssids.setMinLines(3);
        LinearLayout panel=col();panel.setPadding(dp(16),0,dp(16),0);add(panel,name);gap(panel,8);add(panel,ssids);gap(panel,8);
        add(panel,button("Add current Wi-Fi",()->{String s=HomeMonitor.ssid(this);if(s.isEmpty()){if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},LOC);toast("Connect to Wi-Fi, grant precise location, then retry.");return;}String val=ssids.getText().toString();if(Arrays.asList(val.split("\n")).contains(s))return;ssids.setText(val.isEmpty()?s:val+"\n"+s);}));
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(index<0?"Add location":"Edit location").setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Save",null);
        if(index>=0)builder.setNeutralButton("Remove",(a,b)->new AlertDialog.Builder(this).setTitle("Remove location?").setNegativeButton("Cancel",null).setPositiveButton("Remove",(x,y)->{homes.remove(index);HomeMonitor.saveLocations(this,homes);afterReminderChange(false);showSettings();}).show());
        AlertDialog dialog=builder.create();dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
            String n=name.getText().toString().trim();if(n.isEmpty()){name.setError("Name required");return;}
            LinkedHashSet<String> set=new LinkedHashSet<>();for(String s:ssids.getText().toString().split("\n"))if(!s.isEmpty())set.add(s);
            if(set.isEmpty()){ssids.setError("Add at least one Wi-Fi network");return;}
            try{JSONObject o=new JSONObject();o.put("id",old==null?UUID.randomUUID().toString():old.optString("id"));o.put("name",n);o.put("ssids",new JSONArray(set));o.put("enabled",old==null||old.optBoolean("enabled",true));if(index<0)homes.put(o);else homes.put(index,o);HomeMonitor.saveLocations(this,homes);dialog.dismiss();afterReminderChange(false);if(HomeMonitor.shouldRun(this))HomeMonitor.check(this,false);showSettings();}catch(Exception e){fail(e);}
        }));showDialog(dialog);
    }
    void chooseFolder(){if(busy||importing||memoryWorking||recorder!=null||TranscriptionQueue.running()){toast("Finish the current operation first");return;}Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);pickerOpen=true;startActivityForResult(i,FOLDER);}
    void pickModel(int request){if(busy||importing||memoryWorking||recorder!=null||TranscriptionQueue.running()){toast("Finish the current operation first");return;}Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);pickerOpen=true;startActivityForResult(i,request);}
    void copy(InputStream in,OutputStream out)throws IOException{byte[] buf=new byte[262144];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);}
    void confirmModel(Uri uri,int kind){
        LinearLayout panel=col();pad(panel,16);
        add(panel,text("Only import models from a source you trust. You can enter the SHA-256 published by that source to verify the exact file.",14,MUTED));
        gap(panel,8);EditText checksum=input("Expected SHA-256 (optional)","",false);add(panel,checksum);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Import offline model").setView(panel)
            .setNegativeButton("Cancel",null).setPositiveButton("Import",null).create();
        dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
            String hash=checksum.getText().toString().trim();
            if(!hash.isEmpty()&&!hash.matches("(?i)[0-9a-f]{64}")){checksum.setError("Enter a 64-character SHA-256 hash");return;}
            dialog.dismiss();importModel(uri,kind,hash);
        }));showDialog(dialog);
    }
    void importModel(Uri uri,int kind,String expected){
        if(busy||importing||memoryWorking||TranscriptionQueue.running()){toast("Finish the current operation first");return;}
        importing=true;toast("Importing model into private storage…");
        io.execute(()->{File dest=modelFiles[kind],temp=new File(dest.getPath()+".partial");try{
            final String digest;
            try(InputStream in=getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(temp)){
                if(in==null)throw new IOException("Cannot read model file");digest=SafeImport.model(in,out,kind,expected);out.getFD().sync();
            }
            if(!temp.renameTo(dest))throw new IOException("Cannot finish model import");
            store.prefs.edit().putString("model_sha256_"+kind,digest).apply();
            main.post(()->{toast(expected.isEmpty()?"Model imported (hash recorded)":"Model imported (SHA-256 matched)");TranscriptionQueue.wake(this);});
        }catch(Exception ex){main.post(()->fail(ex));}finally{temp.delete();importing=false;main.post(()->{if("settings".equals(screen))showSettings();});}});
    }
    void recover(){
        if(!ensureFolder()||busy||importing||memoryWorking)return;
        File dir=new File(getFilesDir(),"pending");File[] files=dir.listFiles((d,n)->n.endsWith(".wav"));if(files==null||files.length==0){toast("No pending recordings");return;}busy=true;
        io.execute(()->{for(File f:files)try{String key=f.getName().replace(".wav","");ZonedDateTime t=Instant.ofEpochMilli(Long.parseLong(key)).atZone(ZoneId.systemDefault());File tf=new File(f.getPath()+".time");if(tf.exists()){try(InputStream in=new FileInputStream(tf)){ByteArrayOutputStream out=new ByteArrayOutputStream();copy(in,out);t=ZonedDateTime.parse(out.toString("UTF-8"));}catch(Exception ignored){}}saveRecording(f,t);}catch(Exception e){main.post(()->fail(e));}busy=false;main.post(()->{toast("Recovery checked");if("settings".equals(screen))showSettings();});});
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);pickerOpen=false;if(store.ready()&&deadlinePassed())lockVault();if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(!"content".equals(data.getData().getScheme())){toast("Select a file using Android’s document picker");return;}
        if(request==FOLDER){try{store.setTree(data.getData(),data.getFlags());unlockPromptPolicy.reset();lockVault();}catch(Exception e){fail(e);}}
        else if(request==LLM_MODEL||request==STT_MODEL){if(ensureFolder())confirmModel(data.getData(),request==LLM_MODEL?0:1);else toast("Unlock and select the model again");}
    }
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] grant){super.onRequestPermissionsResult(req,p,grant);
        if(req==MIC){if(grant.length>0&&grant[0]==PackageManager.PERMISSION_GRANTED)startRecording();else toast("Microphone permission required");}
        else if(req==LOC||req==NOTIFY){
            boolean ok=req==LOC?checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED:(grant.length>0&&grant[0]==PackageManager.PERMISSION_GRANTED);
            if(ok&&HomeMonitor.shouldRun(this))startMonitoring();
            else if(!ok)toast("Permission not granted. Related reminders may be delayed or unavailable.");
            if("reminders".equals(screen))showReminders();
            if("settings".equals(screen))showSettings();
        }
    }
    @Override protected void onResume(){
        super.onResume();resumed=true;background=false;HomeMonitor.foregroundVisible=true;if(store==null)return;
        if(lockPending||store.ready()&&deadlinePassed()){lockVault();}
        else if(!store.ready()&&!vaultBusy&&!"unlock".equals(screen)){showGate();}
        else if(store.ready())resetAutoLock(false);
        Reminders.schedule(this,false);
        if(HomeMonitor.shouldRun(this)&&HomeMonitor.configured(this)&&!HomeMonitor.running&&Reminders.notifications(this)&&checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED){
            try{startForegroundService(new Intent(this,HomeMonitor.class));}catch(Exception ignored){}
        }
        if(!lockPending&&store.ready()&&"reminders".equals(screen)&&recorder==null)showReminders();
        main.post(this::maybeAutoFingerprint);
    }
    @Override protected void onPause(){resumed=false;super.onPause();HomeMonitor.foregroundVisible=false;flushEdit();if(recorder!=null){stopRecording();}if(player!=null){player.release();player=null;}}
    @Override protected void onStop(){
        super.onStop();background=true;
        if(biometricCancel!=null){biometricCancel.cancel();biometricCancel=null;}
        if(isFinishing()||lockPending||deadlinePassed()||vaultBusy){lockVault();return;}
        if(store.ready()){
            if(pickerOpen&&lockMinutes()==0){lockTimer.clear();main.removeCallbacks(autoLock);return;}
            resetAutoLock(true);
            if(deadlinePassed())lockVault();
        }else if(!pickerOpen)lockVault();
    }
    @Override protected void onDestroy(){
        resumed=false;disposed=true;super.onDestroy();main.removeCallbacks(tick);main.removeCallbacks(autoLock);flushEdit();
        // Activity destruction is not an unlocked session restore; never preserve answers in saved state.
        background=true;lockVault();
        if(lockPending){store.lock();lockPending=false;main.removeCallbacks(lockRetry);}
        io.shutdown();analysisIO.shutdown();
    }
    void backPage(){
        if("unlock".equals(screen)){finish();return;}
        if(recorder!=null){stopRecording();return;}
        if("editor".equals(screen)&&editDate!=null){showTimeline(editDate);return;}
        if("timeline".equals(screen)){navigate("notes");return;}
        if("index-results".equals(screen)){showIndex();return;}
        if("index".equals(screen)){navigate("memory");return;}
        navigate("capture");
    }
    @Override public void onBackPressed(){if(recorder!=null||!"capture".equals(screen)){backPage();return;}super.onBackPressed();}
}
