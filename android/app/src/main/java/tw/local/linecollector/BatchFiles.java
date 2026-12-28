package tw.local.linecollector;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import org.json.*;

/** Immutable pending files, one active file. Call under Store.LOCK. */
final class BatchFiles {
    static final String NAME="LINE_BATCH_\\d{4}-\\d{2}-\\d{2}_[a-f0-9-]{36}\\.jsonl";
    final File active,pending,archive;
    BatchFiles(File root){active=new File(root,"current.jsonl");pending=new File(root,"pending");archive=new File(root,"archive");}
    static void mkdir(File f)throws IOException{if(!f.isDirectory()&&!f.mkdirs())throw new IOException("mkdir");}
    static List<File> list(File dir){
        File[] a=dir.listFiles(f->f.isFile()&&f.getName().matches(NAME));
        List<File> r=a==null?new ArrayList<>():new ArrayList<>(Arrays.asList(a));
        r.sort(Comparator.comparingLong(File::lastModified).thenComparing(File::getName));return r;
    }
    static void trimTail(File f)throws IOException{
        if(!f.exists())return;
        try(RandomAccessFile a=new RandomAccessFile(f,"rw")){
            long n=a.length();while(n>0){a.seek(n-1);if(a.read()=='\n')break;n--;}
            if(n!=a.length()){a.setLength(n);a.getFD().sync();}
        }
    }
    static void move(File a,File b)throws IOException{
        mkdir(b.getParentFile());
        if(b.exists())throw new IOException("batch already exists");
        Files.move(a.toPath(),b.toPath(),StandardCopyOption.ATOMIC_MOVE);
    }
    File rotate(long now)throws IOException{
        trimTail(active);
        if(!active.exists()||active.length()==0)return null;
        File dest=new File(pending,"LINE_BATCH_"+Protocol.day(now)+"_"+UUID.randomUUID()+".jsonl");
        move(active,dest);return dest;
    }
    void append(String row,long now)throws IOException{
        mkdir(active.getParentFile());trimTail(active);
        byte[] bytes=(row+"\n").getBytes(StandardCharsets.UTF_8);
        if(bytes.length>Protocol.MAX_CHARS)throw new IOException("row too large");
        if(active.length()>0&&(active.length()+bytes.length>Protocol.MAX_CHARS||
            Files.readAllLines(active.toPath(),StandardCharsets.UTF_8).size()>=Protocol.MAX_ROWS))rotate(now);
        try(FileOutputStream out=new FileOutputStream(active,true)){out.write(bytes);out.getFD().sync();}
    }
    JSONObject payload(File f)throws Exception{
        if(!f.isFile()||!f.getName().matches(NAME)||f.length()>Protocol.MAX_CHARS)throw new IOException("invalid pending file");
        String content=new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);
        if(content.isEmpty()||!content.endsWith("\n"))throw new IOException("incomplete pending");
        int count=0;
        for(String l:content.split("\n",-1)){
            if(l.isEmpty())continue;
            JSONObject row=new JSONObject(l);
            if(!Protocol.validId(row.optString("chatId"))||!(row.opt("messageId") instanceof String)||
                Protocol.messageId(row.opt("messageId")).isEmpty())throw new IOException("invalid pending row");
            count++;
        }
        if(count>Protocol.MAX_ROWS)throw new IOException("too many rows");
        return new JSONObject().put("fileName",f.getName()).put("content",content).put("count",count);
    }
    void acknowledge(File f,long now)throws IOException{move(f,new File(new File(archive,Protocol.day(now)),f.getName()));}
    static boolean oldDay(String name,int days,LocalDate today){
        if(days<=0||!name.matches("\\d{4}-\\d{2}-\\d{2}"))return false;
        try{return LocalDate.parse(name).isBefore(today.minusDays(days-1));}catch(Exception e){return false;}
    }
    void cleanup(int days,LocalDate today){
        File[] dirs=archive.listFiles(File::isDirectory);if(dirs==null)return;
        for(File dir:dirs)if(oldDay(dir.getName(),days,today)){
            File[] files=dir.listFiles();if(files==null)continue;
            // Only recognized generated batches; never touch unexpected names or pending.
            for(File f:files)if(f.isFile()&&f.getName().matches(NAME))f.delete();
            dir.delete();
        }
    }
    long waitingRows()throws IOException{
        long count=0;
        List<File> files=list(pending);if(active.isFile())files.add(active);
        // Only complete JSONL lines count; a torn tail is not a message.
        for(File f:files)try(InputStream in=new BufferedInputStream(new FileInputStream(f))){
            byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)for(int i=0;i<n;i++)if(buf[i]=='\n')count++;
        }
        return count;
    }
    List<File> recent(LocalDate today){
        List<File> r=new ArrayList<>();if(active.isFile())r.add(active);r.addAll(list(pending));
        for(int i=0;i<3;i++)r.addAll(list(new File(archive,today.minusDays(i).toString())));
        return r;
    }
}
