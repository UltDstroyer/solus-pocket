package me.solus.pocket;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class NoteStore {
    private static final Object WRITE_LOCK=new Object();
    static final int MAX_NOTE_BYTES=8*1024*1024;
    private static String indexedTree="",indexedScope="";
    private static MemoryCatalog cachedCatalog;
    private static final Map<LocalDate,PersistentMemoryIndex.Day> indexedDays=new HashMap<>();
    final Context c;
    final SharedPreferences prefs;
    NoteStore(Context c) {this.c=c.getApplicationContext(); prefs=this.c.getSharedPreferences("solus",0);}
    boolean folderReady() { String s=prefs.getString("tree",""); if(s.isEmpty()) return false; try { Uri u=Uri.parse(s); for(android.content.UriPermission p:c.getContentResolver().getPersistedUriPermissions()) if(p.getUri().equals(u)&&p.isReadPermission()&&p.isWritePermission()) return true; }catch(Exception e){} return false; }
    boolean ready(){return folderReady()&&VaultSession.ready(activeTree());}
    void lock(){synchronized(WRITE_LOCK){VaultSession.lock();indexedDays.clear();cachedCatalog=null;}}
    String activeTree(){return prefs.getString("tree","");}
    private boolean pendingPrivateData(){
        for(String name:new String[]{"pending","recovery"}){
            File[] files=new File(c.getFilesDir(),name).listFiles();
            if(files!=null)for(File f:files)if(f.isFile())return true;
        }
        return TranscriptionQueue.count(c)>0;
    }
    void releaseStaleGrants(){synchronized(WRITE_LOCK){
        String keep=activeTree();
        for(UriPermission permission:c.getContentResolver().getPersistedUriPermissions()){
            if(permission.getUri().toString().equals(keep))continue;
            int flags=(permission.isReadPermission()?Intent.FLAG_GRANT_READ_URI_PERMISSION:0)
                |(permission.isWritePermission()?Intent.FLAG_GRANT_WRITE_URI_PERMISSION:0);
            try{c.getContentResolver().releasePersistableUriPermission(permission.getUri(),flags);}catch(SecurityException ignored){}
        }
    }}
    void setTree(Uri u, int flags) throws IOException {synchronized(WRITE_LOCK){
        if(u==null||!"content".equals(u.getScheme())||!DocumentsContract.isTreeUri(u))
            throw new IOException("Choose a folder with Android's document picker");
        int f=flags&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if((f&3)!=3)throw new IOException("Read and write access required");
        String old=activeTree();
        boolean changed=!old.equals(u.toString());
        if(changed&&!old.isEmpty()&&pendingPrivateData())
            throw new IOException("Recover pending recordings, transcriptions and drafts before changing folders.");
        c.getContentResolver().takePersistableUriPermission(u,f);
        try{
            Uri selected=DocumentsContract.buildDocumentUriUsingTree(u,DocumentsContract.getTreeDocumentId(u));
            dir(selected,"Daily");dir(selected,"Audio");
            if(!prefs.edit().putString("tree",u.toString()).commit())throw new IOException("Could not save folder access");
        }catch(Exception e){
            if(changed)try{c.getContentResolver().releasePersistableUriPermission(u,f);}catch(Exception ignored){}
            throw new IOException("Could not open the selected notes folder",e);
        }
        if(changed){VaultSession.lock();indexedDays.clear();cachedCatalog=null;indexedTree=activeTree();}
        releaseStaleGrants();
    }}
    Uri tree() throws IOException {if(!folderReady())throw new IOException("Choose your notes folder in Settings");return Uri.parse(prefs.getString("tree",""));}
    Uri root() throws IOException {Uri u=tree();return DocumentsContract.buildDocumentUriUsingTree(u,DocumentsContract.getTreeDocumentId(u));}
    static class Entry {
        final String name; final Uri uri; final String mime; final long modified,size;
        Entry(String n,Uri u,String m,long mod,long s){name=n;uri=u;mime=m;modified=mod;size=s;}
    }
    List<Entry> children(Uri parent) throws IOException {
        ArrayList<Entry> out=new ArrayList<>();
        Uri list=DocumentsContract.buildChildDocumentsUriUsingTree(parent,DocumentsContract.getDocumentId(parent));
        String[] cols={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_LAST_MODIFIED,DocumentsContract.Document.COLUMN_SIZE};
        try(Cursor cur=c.getContentResolver().query(list,cols,null,null,null)) {
            if(cur==null)throw new IOException("Folder unavailable");
            while(cur.moveToNext()){if(cur.isNull(0)||cur.isNull(1))continue;out.add(new Entry(cur.getString(1),DocumentsContract.buildDocumentUriUsingTree(parent,cur.getString(0)),cur.getString(2),cur.isNull(3)?0:cur.getLong(3),cur.isNull(4)?-1:cur.getLong(4)));}
        }catch(SecurityException e){throw new IOException("Folder permission lost",e);}
        return out;
    }
    Entry find(Uri parent,String name)throws IOException {Entry found=null;for(Entry e:children(parent))if(e.name.equals(name)){if(found!=null)throw new IOException("Multiple files have the same name; resolve the duplicate in your notes folder");found=e;}return found;}
    Uri dir(Uri parent,String name)throws IOException {
        Entry e=find(parent,name);if(e!=null){if(!DocumentsContract.Document.MIME_TYPE_DIR.equals(e.mime))throw new IOException(name+" is not a folder");return e.uri;}
        Uri u=DocumentsContract.createDocument(c.getContentResolver(),parent,DocumentsContract.Document.MIME_TYPE_DIR,name);
        if(u==null)throw new IOException("Cannot create folder "+name);return u;
    }
    Uri daily()throws IOException{return dir(root(),"Daily");}
    Uri audio(LocalDate d)throws IOException{return dir(dir(root(),"Audio"),d.toString());}
    private static final String EXT=".solus";
    private static final long MAX_AUDIO=512L*1024*1024;
    Entry encrypted(Uri parent,String logical)throws IOException{return find(parent,logical+EXT);}
    private Uri encryptedTarget(Uri parent,String logical)throws IOException{
        Entry e=encrypted(parent,logical);
        if(e!=null)return e.uri;
        Uri u=DocumentsContract.createDocument(c.getContentResolver(),parent,"application/octet-stream",logical+EXT);
        if(u==null)throw new IOException("Cannot create encrypted file");
        return u;
    }
    private void requireReady()throws IOException{if(!ready())throw new IOException("Unlock your vault first");}
    private byte[] key()throws IOException{return VaultSession.key(activeTree());}
    private void encryptTo(InputStream in,OutputStream out,String path,long max)throws IOException{
        byte[] k=key();try{VaultCrypto.encrypt(in,out,k,path,max);}finally{Arrays.fill(k,(byte)0);}
    }
    private void decryptTo(InputStream in,OutputStream out,String path,long max)throws IOException{
        byte[] k=key();try{VaultCrypto.decrypt(in,out,k,path,max);}finally{Arrays.fill(k,(byte)0);}
    }
    private InputStream input(Uri u)throws IOException{InputStream in=c.getContentResolver().openInputStream(u);if(in==null)throw new IOException("Cannot read file");return in;}
    private OutputStream output(Uri u)throws IOException{OutputStream out=c.getContentResolver().openOutputStream(u,"wt");if(out==null)throw new IOException("Cannot write file");return out;}
    private String readEncrypted(Uri u,String path)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(InputStream in=input(u)){decryptTo(in,out,path,MAX_NOTE_BYTES);}
        return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(out.toByteArray())).toString();
    }
    private void writeEncrypted(Uri u,String path,String value)throws IOException{
        try(InputStream in=new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));OutputStream out=output(u)){encryptTo(in,out,path,MAX_NOTE_BYTES);}
    }
    List<Entry> notes()throws IOException {
        requireReady();ArrayList<Entry> out=new ArrayList<>();
        for(Entry e:children(daily()))if(e.name.matches("\\d{4}-\\d{2}-\\d{2}\\.md\\.solus")&&!DocumentsContract.Document.MIME_TYPE_DIR.equals(e.mime))out.add(new Entry(e.name.substring(0,e.name.length()-EXT.length()),e.uri,e.mime,e.modified,e.size));
        out.sort((a,b)->b.name.compareTo(a.name));return out;
    }
    private File indexDirectory(String scope){return new File(new File(c.getNoBackupFilesDir(),"memory-index"),scope);}
    private android.util.AtomicFile indexFile(File folder,LocalDate d){return new android.util.AtomicFile(new File(folder,d+PersistentMemoryIndex.EXT));}
    private void pruneIndex(File folder,Set<LocalDate> seen){
        try{File[] files=folder.listFiles();if(files==null)return;
            for(File f:files){String n=f.getName();if(n.length()<10||!n.substring(10).matches("\\.idx\\.solus(?:\\.(?:bak|new))?"))continue;
                try{LocalDate d=LocalDate.parse(n.substring(0,10));if(!seen.contains(d))indexFile(folder,d).delete();}catch(RuntimeException ignored){}
            }
        }catch(RuntimeException ignored){}
    }
    private void invalidateIndexDay(LocalDate d){
        indexedDays.remove(d);
        try{indexFile(indexDirectory(PersistentMemoryIndex.scope(VaultSession.meta(activeTree()),activeTree())),d).delete();}catch(Exception ignored){}
    }
    MemoryCatalog catalog()throws IOException{return catalog(false);}
    MemoryCatalog catalog(boolean force)throws IOException {synchronized(WRITE_LOCK){
        requireReady();String root=activeTree(),scope=PersistentMemoryIndex.scope(VaultSession.meta(root),root);
        File folder=indexDirectory(scope);
        if(force||!root.equals(indexedTree)||!scope.equals(indexedScope)){indexedTree=root;indexedScope=scope;indexedDays.clear();cachedCatalog=null;}
        if(force)pruneIndex(folder,Collections.emptySet());
        Map<LocalDate,PersistentMemoryIndex.Day> nextDays=new HashMap<>(indexedDays);Set<LocalDate> seen=new HashSet<>();Map<LocalDate,List<MemoryCatalog.Record>> replacements=new HashMap<>();
        for(Entry e:notes()){
            LocalDate d;try{d=LocalDate.parse(e.name.substring(0,10));}catch(Exception ex){continue;}
            if(!seen.add(d))throw new IOException("Duplicate dated note files");
            PersistentMemoryIndex.Stamp stamp=new PersistentMemoryIndex.Stamp(e.uri.toString(),e.modified,e.size,null);
            PersistentMemoryIndex.Day old=nextDays.get(d);
            PersistentMemoryIndex.Day resolved=PersistentMemoryIndex.resolve(stamp,old,new PersistentMemoryIndex.Access(){
                public PersistentMemoryIndex.Day restore()throws IOException{
                    if(force)return null;
                    byte[] k=key();try(InputStream in=indexFile(folder,d).openRead()){return PersistentMemoryIndex.read(in,k,scope,d);}finally{Arrays.fill(k,(byte)0);}
                }
                public byte[] sourceHeader()throws IOException{try(InputStream in=input(e.uri)){return PersistentMemoryIndex.header(in);}}
                public PersistentMemoryIndex.Day rebuild()throws IOException{
                    ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] header;
                    try(BufferedInputStream in=new BufferedInputStream(input(e.uri))){in.mark(PersistentMemoryIndex.HEADER_BYTES);header=PersistentMemoryIndex.header(in);in.reset();decryptTo(in,out,"Daily/"+e.name,MAX_NOTE_BYTES);}
                    String raw=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(out.toByteArray())).toString();
                    return new PersistentMemoryIndex.Day(d,stamp.withHeader(header),MemoryCatalog.parse(d,raw));
                }
                public void persist(PersistentMemoryIndex.Day day)throws IOException{
                    if(!folder.isDirectory()&&!folder.mkdirs())throw new IOException("Cannot create index directory");
                    android.util.AtomicFile a=indexFile(folder,d);byte[] k=key();FileOutputStream os=null;
                    try{os=a.startWrite();PersistentMemoryIndex.write(os,day,k,scope);a.finishWrite(os);os=null;}
                    catch(IOException|RuntimeException ex){if(os!=null)a.failWrite(os);throw ex;}finally{Arrays.fill(k,(byte)0);}
                }
            });
            nextDays.put(d,resolved);if(resolved!=old)replacements.put(d,resolved.records);
        }
        nextDays.keySet().retainAll(seen);
        Set<LocalDate> removed=cachedCatalog==null?new HashSet<>():new HashSet<>(cachedCatalog.dates.keySet());removed.removeAll(seen);
        if(cachedCatalog==null){MemoryCatalog next=new MemoryCatalog();for(Map.Entry<LocalDate,PersistentMemoryIndex.Day> e:nextDays.entrySet())replacements.put(e.getKey(),e.getValue().records);next.addBatch(replacements,removed);cachedCatalog=next;}
        else if(!removed.isEmpty()||!replacements.isEmpty()){MemoryCatalog next=new MemoryCatalog(cachedCatalog);next.addBatch(replacements,removed);cachedCatalog=next;}
        indexedDays.clear();indexedDays.putAll(nextDays);pruneIndex(folder,seen);
        return cachedCatalog;
    }}
    void deleteDate(LocalDate d)throws IOException{synchronized(WRITE_LOCK){
        requireReady();Entry e=encrypted(daily(),d+".md");invalidateIndexDay(d);
        if(e!=null&&!DocumentsContract.deleteDocument(c.getContentResolver(),e.uri))throw new IOException("Delete failed");
    }}
    String readSummary(String name,String fingerprint)throws IOException {synchronized(WRITE_LOCK){
        requireReady();Entry folder=find(root(),"Summaries");if(folder==null)return null;
        Entry e=encrypted(folder.uri,name+".md");if(e==null)return null;
        String raw=readEncrypted(e.uri,"Summaries/"+name+".md");
        String prefix="<!-- source:"+fingerprint+" -->\n";
        return raw.startsWith(prefix)?raw.substring(prefix.length()):null;
    }}
    void writeSummary(String expected,String name,String fingerprint,String text)throws IOException {synchronized(WRITE_LOCK){
        requireReady();if(!activeTree().equals(expected))throw new IOException("Notes folder changed");
        Uri u=encryptedTarget(dir(root(),"Summaries"),name+".md");
        String path="Summaries/"+name+".md",content="<!-- source:"+fingerprint+" -->\n"+text.trim()+"\n";writeEncrypted(u,path,content);
        if(!readEncrypted(u,path).equals(content))throw new IOException("Summary write could not be verified");
    }}
    // Per-vault settings in app-private storage; authenticated with the same vault master key.
    String[] readShortcuts()throws IOException{synchronized(WRITE_LOCK){
        requireReady();
        String name=MemoryShortcuts.fileName(VaultSession.meta(activeTree()));
        File f=new File(c.getFilesDir(),name);
        android.util.AtomicFile atomic=new android.util.AtomicFile(f);
        byte[] k=key();
        try(InputStream in=atomic.openRead()){return MemoryShortcuts.read(in,k,name);}
        catch(FileNotFoundException e){
            if(!f.exists()&&!new File(f.getPath()+".bak").exists())return MemoryShortcuts.defaults();
            throw e;
        }finally{Arrays.fill(k,(byte)0);}
    }}
    void saveShortcuts(String expectedTree,long expectedEpoch,String[] prompts)throws IOException{synchronized(WRITE_LOCK){
        requireReady();
        if(!activeTree().equals(expectedTree)||VaultSession.epoch()!=expectedEpoch)throw new IOException("Vault changed; reopen the shortcut editor");
        String[] valid=MemoryShortcuts.normalize(prompts);
        String name=MemoryShortcuts.fileName(VaultSession.meta(activeTree()));
        android.util.AtomicFile atomic=new android.util.AtomicFile(new File(c.getFilesDir(),name));
        byte[] k=key();FileOutputStream out=null;
        try{
            out=atomic.startWrite();MemoryShortcuts.write(out,valid,k,name);atomic.finishWrite(out);out=null;
            try(InputStream in=atomic.openRead()){
                if(!Arrays.equals(valid,MemoryShortcuts.read(in,k,name)))throw new IOException("Shortcut save could not be verified");
            }
        }catch(IOException|RuntimeException e){if(out!=null)atomic.failWrite(out);throw e;}
        finally{Arrays.fill(k,(byte)0);}
    }}
    String readDate(LocalDate d)throws IOException {synchronized(WRITE_LOCK){
        requireReady();Entry e=encrypted(daily(),d+".md");return e==null?"# "+d+"\n":readEncrypted(e.uri,"Daily/"+d+".md");
    }}
    private File recovery(LocalDate d){File dir=new File(c.getFilesDir(),"recovery");dir.mkdirs();return new File(dir,d+".md.solus");}
    void saveConflictDraft(LocalDate d,String text)throws IOException{synchronized(WRITE_LOCK){
        requireReady();File folder=new File(c.getFilesDir(),"recovery");folder.mkdirs();
        File f=new File(folder,d+".conflict-"+System.currentTimeMillis()+".md.solus");
        android.util.AtomicFile atomic=new android.util.AtomicFile(f);FileOutputStream out=null;
        try{out=atomic.startWrite();encryptTo(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)),out,"Daily/"+d+".md",MAX_NOTE_BYTES);atomic.finishWrite(out);}
        catch(IOException e){if(out!=null)atomic.failWrite(out);throw e;}
    }}
    String readDraft(File f)throws IOException{
        requireReady();ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(InputStream in=new FileInputStream(f)){
            if(f.getName().endsWith(EXT))decryptTo(in,out,"Daily/"+f.getName().substring(0,10)+".md",MAX_NOTE_BYTES);
            else {byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){out.write(buf,0,n);if(out.size()>MAX_NOTE_BYTES)throw new IOException("Draft too large");}}
        }return out.toString("UTF-8");
    }
    void saveDate(LocalDate d,String text)throws IOException { synchronized(WRITE_LOCK){
        requireReady();byte[] bytes=text.getBytes(StandardCharsets.UTF_8);if(bytes.length>MAX_NOTE_BYTES)throw new IOException("Note is too large");
        String path="Daily/"+d+".md";
        File backup=recovery(d);android.util.AtomicFile atomic=new android.util.AtomicFile(backup);FileOutputStream os=null;
        try{os=atomic.startWrite();encryptTo(new ByteArrayInputStream(bytes),os,path,MAX_NOTE_BYTES);atomic.finishWrite(os);}catch(IOException e){if(os!=null)atomic.failWrite(os);throw e;}
        invalidateIndexDay(d);Uri u=encryptedTarget(daily(),d+".md");writeEncrypted(u,path,text);
        if(!text.equals(readEncrypted(u,path)))throw new IOException("Note write could not be verified; encrypted recovery copy retained");
        backup.delete();
    }}
    boolean saveDateIfUnchanged(String expectedTree,LocalDate d,String expected,String text)throws IOException {
        synchronized(WRITE_LOCK){if(!activeTree().equals(expectedTree)||!readDate(d).equals(expected))return false;saveDate(d,text);return true;}
    }
    interface NoteUpdate {String apply(String existing)throws IOException;}
    void updateDate(LocalDate d,NoteUpdate update)throws IOException {
        synchronized(WRITE_LOCK){
            String old=readDate(d),changed=update.apply(old);
            if(!old.equals(changed))saveDate(d,changed);
        }
    }
    void updateForTree(String expected,LocalDate d,NoteUpdate update)throws IOException {
        synchronized(WRITE_LOCK){if(!prefs.getString("tree","").equals(expected))throw new IOException("Notes folder changed");updateDate(d,update);}
    }
    void append(LocalDate d,String part)throws IOException {updateDate(d,old->NoteFormat.append(old,part));}
    List<String> recordings(LocalDate day)throws IOException {
        ArrayList<String> out=new ArrayList<>();
        Entry parent=find(dir(root(),"Audio"),day.toString());
        if(parent!=null)for(Entry e:children(parent.uri))if(!DocumentsContract.Document.MIME_TYPE_DIR.equals(e.mime)&&e.name.endsWith(EXT)&&NoteFormat.knownAudio(day,e.name.substring(0,e.name.length()-EXT.length())))out.add(e.name.substring(0,e.name.length()-EXT.length()));
        Collections.sort(out);return out;
    }
    List<LocalDate> recordedDays()throws IOException {
        requireReady();ArrayList<LocalDate> days=new ArrayList<>();
        for(Entry e:children(dir(root(),"Audio")))if(DocumentsContract.Document.MIME_TYPE_DIR.equals(e.mime)){
            try{days.add(LocalDate.parse(e.name));}catch(java.time.format.DateTimeParseException ignored){}
        }
        return days;
    }
    private static java.security.MessageDigest digest(){try{return java.security.MessageDigest.getInstance("SHA-256");}catch(Exception e){throw new IllegalStateException(e);}}
    private static byte[] hash(InputStream in,long max)throws IOException{
        java.security.MessageDigest d=digest();byte[] buf=new byte[65536];int n;long total=0;while((n=in.read(buf))!=-1){if((total+=n)>max)throw new IOException("File too large");d.update(buf,0,n);}return d.digest();
    }
    private byte[] encryptedHash(Uri u,String path,long max)throws IOException{
        java.security.MessageDigest d=digest();
        try(InputStream in=input(u)){decryptTo(in,new OutputStream(){public void write(int b){d.update((byte)b);}public void write(byte[] b,int off,int len){d.update(b,off,len);}},path,max);}
        return d.digest();
    }
    String addAudio(File source,ZonedDateTime z)throws IOException {synchronized(WRITE_LOCK){
        requireReady();String name=z.format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss_SSS",Locale.ROOT))+"_"+z.toInstant().toEpochMilli()+".wav";
        Uri parent=audio(z.toLocalDate());String path="Audio/"+z.toLocalDate()+"/"+name;
        Entry existing=encrypted(parent,name);byte[] expected;
        try(InputStream in=new FileInputStream(source)){expected=hash(in,MAX_AUDIO);}
        if(existing!=null){
            if(Arrays.equals(expected,encryptedHash(existing.uri,path,MAX_AUDIO)))return name;
            throw new IOException("Recording already exists but differs; staged audio retained");
        }
        Uri u=encryptedTarget(parent,name);
        try{try(InputStream in=new FileInputStream(source);OutputStream out=output(u)){encryptTo(in,out,path,MAX_AUDIO);}
            if(!Arrays.equals(expected,encryptedHash(u,path,MAX_AUDIO)))throw new IOException("Audio verification failed");
        }catch(IOException e){try{DocumentsContract.deleteDocument(c.getContentResolver(),u);}catch(Exception ignored){}throw e;}
        return name;
    }}
    void copyAudioTo(LocalDate d,String name,File target)throws IOException{synchronized(WRITE_LOCK){
        requireReady();if(!NoteFormat.knownAudio(d,name))throw new IOException("Invalid recording reference");
        Entry e=encrypted(audio(d),name);if(e==null)throw new IOException("Audio not found");
        try(InputStream in=input(e.uri);OutputStream out=new FileOutputStream(target)){decryptTo(in,out,"Audio/"+d+"/"+name,MAX_AUDIO);}
        catch(IOException ex){target.delete();throw ex;}
    }}
    private static String slot(long gen){return "SolusVault."+(gen%2)+".svk";}
    byte[] envelope()throws IOException{synchronized(WRITE_LOCK){
        byte[] highest=null;boolean present=false;
        for(int i=0;i<2;i++){
            Entry e=find(root(),"SolusVault."+i+".svk");if(e==null)continue;present=true;
            try(InputStream in=input(e.uri)){DataInputStream d=new DataInputStream(in);byte[] m=new byte[VaultCrypto.META];d.readFully(m);if(d.read()!=-1)continue;long g=VaultCrypto.generation(m);if(highest==null||g>VaultCrypto.generation(highest))highest=m;}catch(IOException ignored){}
        }
        if(present&&highest==null)throw new IOException("Vault header damaged. Restore a backup.");
        if(highest==null&&hasEncryptedData())throw new IOException("Encrypted files have no vault header. Restore the original header.");
        return highest;
    }}
    private boolean hasEncryptedData()throws IOException{
        for(String name:new String[]{"Daily","Summaries","Audio"}){
            Entry folder=find(root(),name);if(folder==null)continue;
            for(Entry e:children(folder.uri)){
                if(e.name.endsWith(EXT))return true;
                if("Audio".equals(name)&&DocumentsContract.Document.MIME_TYPE_DIR.equals(e.mime))for(Entry f:children(e.uri))if(f.name.endsWith(EXT))return true;
            }
        }return false;
    }
    private void persistHeader(byte[] m)throws IOException{
        long g=VaultCrypto.generation(m);String n=slot(g);Entry old=find(root(),n);
        Uri u=old==null?DocumentsContract.createDocument(c.getContentResolver(),root(),"application/octet-stream",n):old.uri;
        if(u==null)throw new IOException("Cannot save vault header");
        try(OutputStream out=output(u)){out.write(m);}
        try(InputStream in=input(u)){byte[] check=new byte[m.length];new DataInputStream(in).readFully(check);if(in.read()!=-1||!Arrays.equals(check,m))throw new IOException("Vault header verification failed");}
    }
    void signIn(char[] pass,boolean create)throws IOException{synchronized(WRITE_LOCK){
        byte[] m=envelope(),k=null;
        try{
            if(create){if(m!=null)throw new IOException("Vault already exists");k=VaultCrypto.random(32);m=VaultCrypto.wrap(pass,k,VaultCrypto.random(16),1);persistHeader(m);}
            else{if(m==null)throw new IOException("Create a vault password first");k=VaultCrypto.unwrap(pass,m);}
            VaultSession.open(activeTree(),k,m);
        }finally{if(k!=null)Arrays.fill(k,(byte)0);}
    }}
    boolean changePassword(char[] oldPass,char[] newPass)throws IOException{synchronized(WRITE_LOCK){
        requireReady();byte[] m=envelope(),old=VaultCrypto.unwrap(oldPass,m),k=key();
        try{
            if(!Arrays.equals(old,k))throw new IOException("Vault changed; lock and unlock again");
            long g=VaultCrypto.generation(m);
            if(g==Long.MAX_VALUE)throw new IOException("Vault generation exhausted");
            byte[] next=VaultCrypto.wrap(newPass,k,VaultCrypto.id(m),g+1);
            persistHeader(next);VaultSession.update(activeTree(),next);
            Entry previous=find(root(),slot(g));
            try{return previous==null||DocumentsContract.deleteDocument(c.getContentResolver(),previous.uri);}catch(Exception e){return false;}
        }finally{Arrays.fill(old,(byte)0);Arrays.fill(k,(byte)0);}
    }}
    private interface LegacyAction{void apply(Uri parent,Entry e,String path,long max)throws IOException;}
    private void legacy(LegacyAction action)throws IOException{
        for(String folder:new String[]{"Daily","Summaries","Audio"}){
            Entry base=find(root(),folder);if(base==null)continue;
            for(Entry e:children(base.uri)){
                if("Audio".equals(folder)){
                    if(!DocumentsContract.Document.MIME_TYPE_DIR.equals(e.mime))continue;
                    LocalDate day;try{day=LocalDate.parse(e.name);}catch(Exception ex){continue;}
                    for(Entry f:children(e.uri))if(NoteFormat.knownAudio(day,f.name)&&!DocumentsContract.Document.MIME_TYPE_DIR.equals(f.mime))action.apply(e.uri,f,"Audio/"+day+"/"+f.name,MAX_AUDIO);
                }else if(!DocumentsContract.Document.MIME_TYPE_DIR.equals(e.mime)&&("Daily".equals(folder)?e.name.matches("\\d{4}-\\d{2}-\\d{2}\\.md"):e.name.matches("[A-Za-z0-9_.-]+\\.md")))action.apply(base.uri,e,folder+"/"+e.name,MAX_NOTE_BYTES);
            }
        }
    }
    boolean hasLegacy()throws IOException{synchronized(WRITE_LOCK){final boolean[] found={false};legacy((p,e,path,max)->found[0]=true);return found[0];}}
    void finishUnlock(boolean allowMigration)throws IOException{synchronized(WRITE_LOCK){
        if(!VaultSession.authenticated(activeTree()))throw new IOException("Unlock your vault first");
        if(allowMigration)legacy((p,e,path,max)->{
            byte[] expected;try(InputStream in=input(e.uri)){expected=hash(in,max);}
            Entry existing=encrypted(p,e.name);
            Uri u=existing==null?encryptedTarget(p,e.name):existing.uri;
            try{
                if(existing==null)try(InputStream in=input(e.uri);OutputStream out=output(u)){encryptTo(in,out,path,max);}
                if(!Arrays.equals(expected,encryptedHash(u,path,max)))throw new IOException("Conflicting vault file: "+e.name+"; original preserved");
            }catch(IOException ex){if(existing==null)try{DocumentsContract.deleteDocument(c.getContentResolver(),u);}catch(Exception ignored){}throw ex;}
            try(InputStream original=input(e.uri)){
                if(!Arrays.equals(expected,hash(original,max)))throw new IOException("Plaintext changed during migration; both copies retained: "+e.name);
            }
            if(!DocumentsContract.deleteDocument(c.getContentResolver(),e.uri))throw new IOException("Unable to remove plaintext original: "+e.name);
        });
        if(hasLegacy())throw new IOException("Finish migrating old files to unlock the vault");
        VaultSession.activate(activeTree());
    }}
    static String timestamp(ZonedDateTime t){return NoteFormat.timestamp(t);}
    static String header(ZonedDateTime t,String type){return NoteFormat.header(t);}
}
