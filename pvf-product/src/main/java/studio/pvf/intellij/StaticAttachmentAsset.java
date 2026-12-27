package studio.pvf.intellij;

import studio.pvf.workspace.PvfWorkspace;
import studio.pvf.workspace.StaticAttachmentCodec;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;

/** Keep the source layout of the editor session so Undo can restore the original compressed stream. */
final class StaticAttachmentAsset extends BinaryAssetEditor {
    final String path;
    final Charset charset;
    private final Path scratch;
    private final byte[] original;
    private byte[] saved;
    private final String projection;
    static StaticAttachmentAsset open(PvfWorkspace workspace,String path,byte[] bytes,Charset charset)throws IOException{
        if(!StaticAttachmentCodec.supportedPath(path))return null;
        return new StaticAttachmentAsset(path,bytes,workspace.directory(),charset);
    }
    StaticAttachmentAsset(String path,byte[] bytes,Path scratch,Charset charset)throws IOException{
        this.path=path;this.original=bytes.clone();saved=original;this.scratch=scratch;this.charset=charset;
        projection=StaticAttachmentCodec.decode(path,original,charset);
    }
    @Override String kind(){return AttachmentDesignPanel.kind(path);}
    @Override String projection(){return projection;}
    @Override ResourceDesignPanel<?> panel(ResourceDesignPanel.Apply apply){return new AttachmentDesignPanel(this,apply);}
    byte[] encoded(String text)throws IOException{return text.equals(projection)?original:StaticAttachmentCodec.encode(path,text,original,charset);}
    @Override void stage(PvfWorkspace workspace,String path,String text)throws IOException{
        synchronized(workspace){
            if(!Arrays.equals(workspace.readBytes(path),saved))throw new IOException("此附件的草稿内容已变化，请重新打开。");
            byte[] next=encoded(text);
            if(!Arrays.equals(next,saved))workspace.stageBytes(path,next);
            saved=next;
        }
    }
    @Override String describeChanges(byte[] baseline,byte[] live,String text)throws IOException{
        if(!Arrays.equals(live,saved))throw new IOException("附件内容已变化");
        return "原件 "+baseline.length+" 字节 · 当前 "+encoded(text).length+" 字节";
    }
    byte[] readMember(String text,String group)throws IOException{
        var member=StaticAttachmentCodec.member(encoded(text),group);
        if(member.stored()!=null)return member.stored();
        String system=System.getenv("SystemRoot");
        if(system==null)throw new IOException("本机缺少 Windows RAR 解码器");
        Path tar=Path.of(system,"System32","tar.exe");
        if(!Files.isRegularFile(tar))throw new IOException("本机缺少 Windows RAR 解码器："+tar);
        if(member.length()>64*1024*1024)throw new IOException("单个成员超过 64 MiB 交互预览上限");
        Path file=Files.createTempFile(scratch,"rar-member-",".rar");
        try{
            Files.write(file,member.archive());
            var process=new ProcessBuilder(tar.toString(),"-xOf",file.toString()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            var reader=CompletableFuture.supplyAsync(()->{
                try(var stream=process.getInputStream()){return stream.readNBytes(member.length()+1);}
                catch(IOException e){throw new java.util.concurrent.CompletionException(e);}
            });
            try{
                byte[] output=reader.get(15,TimeUnit.SECONDS);
                if(output.length!=member.length()||!process.waitFor(3,TimeUnit.SECONDS)||process.exitValue()!=0)
                    throw new IOException("成员展开长度或解压状态不正确");
                var crc=new CRC32();crc.update(output);
                if(crc.getValue()!=member.crc())throw new IOException("成员展开数据 CRC32 校验失败");
                return output;
            }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("已中断成员解压",e);}
            catch(java.util.concurrent.ExecutionException|java.util.concurrent.TimeoutException e){throw new IOException("读取压缩成员失败或超时",e);}
            finally{process.destroyForcibly();reader.cancel(true);}
        }finally{Files.deleteIfExists(file);}
    }
}
