package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.workspace.NativeAttachmentCodec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;

/** Text spans always refer to the user's current document, with its spacing, attributes and control words. */
record AttachmentDocument(String kind, String source, List<Row> rows, Charset rtfCharset) {
    enum Field { LINE, PATH, HEX, NODE, ATTRIBUTE, XML_TEXT, COMMENT, CDATA, RTF_TEXT, RTF_HEX, CONTROL, METADATA }
    record Row(String group, String label, String display, int start, int end, Field type, int nameStart, int nameEnd) {
        Row(String group,String label,String display,int start,int end,Field type) {
            this(group,label,display,start,end,type,-1,-1);
        }
        Row withNameRange(int from,int to) { return new Row(group,label,display,start,end,type,from,to); }
    }
    private static final Pattern XML_PART=Pattern.compile("<!--(?s:.*?)-->|<\\!\\[CDATA\\[(?s:.*?)\\]\\]>|<\\?(?s:.*?)\\?>|</?[^>\\s]+(?:[^>\"']|\"[^\"]*\"|'[^']*')*>|[^<]+");
    private static final Pattern NAME=Pattern.compile("</?([^\\s/>]+)");
    private static final Pattern ATTRIBUTE=Pattern.compile("([^\\s=/<>]+)\\s*=\\s*(['\"])(.*?)\\2",Pattern.DOTALL);
    private static final Pattern ENTITY=Pattern.compile("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);");
    private static final Pattern CONTROL=Pattern.compile("\\\\([A-Za-z]+)(-?\\d+)? ?");
    private static final Pattern HEX_RUN=Pattern.compile("(?:\\\\'[0-9A-Fa-f]{2})+");

    static AttachmentDocument parse(String kind, String text) throws IOException {
        var rows=new ArrayList<Row>();
        Charset cp=StandardCharsets.US_ASCII;
        switch (kind) {
            case "plain-text", "tool-config" -> {
                int start=0, line=0;
                do {
                    int end=start;
                    while(end<text.length() && text.charAt(end)!='\n' && text.charAt(end)!='\r') end++;
                    String body=text.substring(start,end);
                    if(kind.equals("plain-text")) {
                        String ending=end==text.length()?"末行":text.startsWith("\r\n",end)?"CRLF":text.charAt(end)=='\r'?"CR":"LF";
                        rows.add(new Row(Integer.toString(++line),ending,body,start,end,Field.LINE));
                    } else if(!body.isEmpty()) {
                        if(body.length()<5 || body.charAt(4)!=' ') throw new IOException("工具配置的偏移行不完整");
                        String label=body.substring(0,4);
                        Field type=label.equals("PATH")?Field.PATH:Field.HEX;
                        rows.add(new Row(type==Field.PATH?"工作目录":"原生字节",label,body.substring(5),start+5,end,type));
                    }
                    if(end==text.length()) break;
                    start=end+(text.startsWith("\r\n",end)?2:1);
                } while(start<text.length());
                if(kind.equals("tool-config") && (rows.isEmpty()||rows.getFirst().type()!=Field.PATH))
                    throw new IOException("需要已验证的工具配置路径槽");
            }
            case "xml" -> xml(text,rows);
            case "rar", "executable", "shortcut" -> {
                int start=0;
                for(String line:text.lines().toList()) {
                    var cols=line.split("\\t",4);
                    if(cols.length!=4||!(cols[0].equals("-")||cols[0].equals("+")))throw new IOException("未识别的静态附件布局");
                    int end=start+line.length();
                    rows.add(new Row(cols[1],cols[2],cols[3],end-cols[3].length(),end,
                            cols[0].equals("-")?Field.NODE:Field.METADATA));
                    start=end+1;
                }
                if(rows.isEmpty())throw new IOException("静态附件没有可识别的记录");
            }
            case "rich-text" -> cp=richText(text,rows);
            default -> throw new IOException("未知附件类型");
        }
        return new AttachmentDocument(kind,text,List.copyOf(rows),cp);
    }

    private static void checkXml(String text) throws IOException {
        var factory=XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES,false);
        try {
            var reader=factory.createXMLStreamReader(new StringReader(text.startsWith("\ufeff")?text.substring(1):text));
            try {
                while(reader.hasNext()) if(reader.next()==XMLStreamConstants.DTD) throw new IOException("此视图不支持 DTD");
            } finally { reader.close(); }
        } catch(XMLStreamException e) {throw new IOException("XML 结构无效："+e.getMessage(),e);}
    }
    private static void xml(String text,List<Row> rows) throws IOException {
        checkXml(text);
        var stack=new ArrayDeque<String>();
        var openRows=new ArrayDeque<Integer>();
        Matcher parts=XML_PART.matcher(text);
        while(parts.find()) {
            String token=parts.group(); int offset=parts.start();
            if(token.startsWith("<?"))continue;
            if(token.startsWith("<!--")) {
                rows.add(new Row(String.join("/",stack),"注释",token.substring(4,token.length()-3),offset+4,parts.end()-3,Field.COMMENT));
                continue;
            }
            if(token.startsWith("</")) {
                Matcher tag=NAME.matcher(token);
                if(!tag.find()||stack.isEmpty())throw new IOException("缺少 XML 结束标签");
                int opening=openRows.removeLast();
                rows.set(opening,rows.get(opening).withNameRange(offset+tag.start(1),offset+tag.end(1)));
                stack.removeLast();
                continue;
            }
            if(token.startsWith("<![CDATA[")) {
                rows.add(new Row(String.join("/",stack),"CDATA",token.substring(9,token.length()-3),offset+9,parts.end()-3,Field.CDATA));
            } else if (token.startsWith("<")) {
                Matcher tag=NAME.matcher(token); if(!tag.find())throw new IOException("缺少 XML 节点名称");
                stack.addLast(tag.group(1));String path=String.join("/",stack);
                openRows.addLast(rows.size());
                rows.add(new Row(path,"元素",tag.group(1),offset+tag.start(1),offset+tag.end(1),Field.NODE));
                Matcher attrs=ATTRIBUTE.matcher(token);
                while(attrs.find()) rows.add(new Row(path,"@"+attrs.group(1),unescape(attrs.group(3)),offset+attrs.start(3),
                        offset+attrs.end(3),Field.ATTRIBUTE,offset+attrs.start(1),offset+attrs.end(1)));
                if(token.endsWith("/>")) {stack.removeLast();openRows.removeLast();}
            } else if(!stack.isEmpty()&&!token.isBlank()) {
                rows.add(new Row(String.join("/",stack),"文字",unescape(token),offset,parts.end(),Field.XML_TEXT));
            }
        }
    }
    private static String unescape(String value) {
        return ENTITY.matcher(value).replaceAll(hit->Matcher.quoteReplacement(switch(hit.group(1)) {
            case "amp"->"&";case "lt"->"<";case "gt"->">";case "quot"->"\"";case "apos"->"'";
            default->new String(Character.toChars(hit.group(1).startsWith("#x")?Integer.parseInt(hit.group(1).substring(2),16):Integer.parseInt(hit.group(1).substring(1))));
        }));
    }
    private static Charset richText(String text,List<Row> rows) throws IOException {
        if (!text.startsWith("{\\rtf1")) throw new IOException("缺少 RTF 1 文档头");
        Charset cp=studio.pvf.workspace.NativeAttachmentCodec.rtfCharset(text,Charset.forName("windows-1252"));
        Matcher control=CONTROL.matcher(text),hex=HEX_RUN.matcher(text);
        int level=0,paragraph=1;
        for(int i=0;i<text.length();) {
            char c=text.charAt(i);
            if(c=='{'){level++;i++;continue;}
            if(c=='}'){if(--level<0)throw new IOException("RTF 组结束位置无效");i++;continue;}
            if(c=='\r'||c=='\n'){i++;continue;}
            String group="段落 "+paragraph+" · 层 "+level;
            if(c=='\\') {
                if(hex.region(i,text.length()).lookingAt()) {
                    var bytes=new ByteArrayOutputStream();
                    for(int j=i;j<hex.end();j+=4) bytes.write(Integer.parseInt(text.substring(j+2,j+4),16));
                    String decoded=studio.pvf.workspace.TextCodec.decode(bytes.toByteArray(),cp);
                    rows.add(new Row(group,"编码文字",decoded,i,hex.end(),Field.RTF_HEX));i=hex.end();continue;
                }
                if(control.region(i,text.length()).lookingAt()) {
                    String word=control.group(1);
                    if(word.equals("bin"))throw new IOException("含原生二进制块的 RTF 需要保留该块边界");
                    if(word.equals("par"))paragraph++;
                    if(control.group(2)!=null && !List.of("rtf","ansicpg","u","uc","bin").contains(word))
                        rows.add(new Row(group,"反斜杠指令 "+word,control.group(2),control.start(2),control.end(2),Field.CONTROL));
                    i=control.end();continue;
                }
                if(i+1>=text.length())throw new IOException("RTF 转义符未结束");
                char next=text.charAt(i+1);
                if("\\{}".indexOf(next)>=0)rows.add(new Row(group,"文字",String.valueOf(next),i,i+2,Field.RTF_TEXT));
                i+=2;continue;
            }
            int end=i+1;
            while(end<text.length()&&"\\{}\r\n".indexOf(text.charAt(end))<0)end++;
            if(level>0)rows.add(new Row(group,"文字",text.substring(i,end),i,end,Field.RTF_TEXT));
            i=end;
        }
        if(level!=0)throw new IOException("RTF 组尚未闭合");
        return cp;
    }

    private ScriptEdit.Replacement replace(int start,int end,String value) {
        return new ScriptEdit.Replacement(start,end,source.substring(start,end),value);
    }

    ScriptEdit editXmlName(int index,String value) throws IOException {
        Row row=rows.get(index);
        if(!kind.equals("xml") || row.type()!=Field.ATTRIBUTE && row.type()!=Field.NODE)
            throw new IOException("请选择元素名或属性名");
        if(row.type()==Field.ATTRIBUTE && value.startsWith("@"))value=value.substring(1);
        if(value.isEmpty()||value.codePoints().anyMatch(c->Character.isWhitespace(c)||"<>/=\"'?!&".indexOf(c)>=0))
            throw new IOException("请输入完整的 XML 名称");
        var changes=new ArrayList<ScriptEdit.Replacement>();
        if(row.type()==Field.NODE)changes.add(replace(row.start(),row.end(),value));
        if(row.nameStart()>=0)changes.add(replace(row.nameStart(),row.nameEnd(),value));
        var edit=new ScriptEdit("修改 XML 名称",source,changes);
        checkXml(edit.applyTo(source));
        return edit;
    }

    ScriptEdit editLineEnding(int index,String value) throws IOException {
        Row row=rows.get(index);
        if(row.type()!=Field.LINE)throw new IOException("请选择文本行");
        String ending=switch(value) {
            case "LF"->"\n"; case "CRLF"->"\r\n"; case "CR"->"\r";
            case "末行"->{if(index!=rows.size()-1)throw new IOException("仅最后一行可移除行尾");yield "";}
            default->throw new IOException("请选择 LF、CRLF、CR 或末行");
        };
        int next=index+1<rows.size()?rows.get(index+1).start():source.length();
        if(index>0 && row.start()==row.end() && source.charAt(row.start()-1)=='\r' && ending.equals("\n")
                || next<source.length() && source.charAt(next)=='\n' && ending.equals("\r"))
            throw new IOException("相邻的 CR 和 LF 会合并为空行以外的单个行尾");
        return new ScriptEdit("修改文本行尾",source,List.of(replace(row.end(),next,ending)));
    }

    ScriptEdit edit(int index,String value) throws IOException {
        Row row=rows.get(index);
        if(kind.equals("xml") && row.type()==Field.NODE)return editXmlName(index,value);
        String raw=switch(row.type()) {
            case LINE->{if(value.indexOf('\n')>=0||value.indexOf('\r')>=0||value.indexOf('\0')>=0)throw new IOException("请输入单行文本");yield value;}
            case METADATA->{
                studio.pvf.workspace.StaticAttachmentCodec.validateMetadata(kind,row.label(),value);
                yield value;
            }
            case PATH->{if(!NativeAttachmentCodec.absolute(value))throw new IOException("请输入 256 字节以内的 ASCII 盘符路径");yield value;}
            case HEX->{if(value.length()!=row.end()-row.start() || !value.matches("[0-9A-Fa-f]+"))throw new IOException("原生字节需要保持相同长度");yield value.toUpperCase(Locale.ROOT);}
            case NODE->throw new IOException("请编辑节点内的属性或正文");
            case ATTRIBUTE,XML_TEXT->{
                String s=value.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
                if(row.type()==Field.ATTRIBUTE) s=source.charAt(row.start()-1)=='\''?s.replace("'","&apos;"):s.replace("\"","&quot;");
                yield s;
            }
            case CDATA->{if(value.contains("]]>"))throw new IOException("值包含 CDATA 结束标记");yield value;}
            case COMMENT->{if(value.contains("--")||value.endsWith("-"))throw new IOException("XML 注释不能包含 -- 或以减号结束");yield value;}
            case CONTROL->{try{Integer.parseInt(value);}catch(NumberFormatException ex){throw new IOException("请输入整数控制参数",ex);}yield value;}
            case RTF_TEXT,RTF_HEX->{
                StringBuilder out=new StringBuilder();
                boolean useHex=row.type()==Field.RTF_HEX || value.chars().anyMatch(c->c<32 || c>126);
                for(byte b:studio.pvf.workspace.TextCodec.encode(value,rtfCharset)) {
                    int n=Byte.toUnsignedInt(b);
                    if(useHex)out.append("\\'").append(HexFormat.of().toHexDigits(b));
                    else {char c=(char)n;if("\\{}".indexOf(c)>=0)out.append('\\');out.append(c);}
                }
                yield out.toString();
            }
        };
        var edit=new ScriptEdit("编辑附件字段",source,List.of(new ScriptEdit.Replacement(row.start(),row.end(),source.substring(row.start(),row.end()),raw)));
        if(kind.equals("xml"))checkXml(edit.applyTo(source));
        return edit;
    }
}
