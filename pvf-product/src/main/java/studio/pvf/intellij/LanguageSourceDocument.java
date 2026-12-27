package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Static Lua / Squirrel source navigation. All replacements retain the native lexical token and scope. */
final class LanguageSourceDocument {
    enum Type { WORD, SYMBOL, NUMBER, QUOTED, VERBATIM, LONG, BOOLEAN }
    private record Token(String raw,Type type,int start,int end,int line,int endLine) {}
    record Field(String scope,String statement,String type,String value,int start,int end,String prefix,String suffix,Type lexical) {}
    record Statement(List<String> scope,String role,int line,int start,int end,String source,List<Field> fields) {
        Statement { scope=List.copyOf(scope);fields=List.copyOf(fields); }
    }
    private record Scope(String tag,String label) {}
    private static final Pattern NUMBER=Pattern.compile("[+-]?(?:0[xX][0-9a-fA-F]+|(?:[0-9]+\\.(?!\\.)[0-9]*|\\.[0-9]+|[0-9]+)(?:[eE][+-]?[0-9]+)?)");
    private static final Set<String> CONTINUATION=Set.of("=", "<-", "+","-","*","/","%","<",">","<=",">=","==","!=","~=","and","or","&&","||",",",".",":","..","::","?");
    private static final Set<String> UNARY_PREFIX=Set.of("(","[","{","return","case","!", "not", ";");
    private static final Set<String> DOUBLE_SYMBOL=Set.of("::","<-","<=",">=","==","~=","!=","&&","||","..","++","--","+=","-=","*=","/=","<<",">>");
    private final String source;
    private final boolean lua,identifiers;
    private static final Set<String> LUA_WORDS=Set.of("and","break","do","else","elseif","end","for","function","goto","if","in","local","nil","not","or","repeat","return","then","until","while");
    private static final Set<String> SQUIRREL_WORDS=Set.of("base","break","case","catch","class","clone","const","constructor","continue","default","delete","do","else","enum","extends","for","foreach","function","if","in","instanceof","local","null","resume","return","static","switch","this","throw","try","typeof","while","yield","__LINE__","__FILE__","rawcall");
    private boolean reserved(String word){return (lua?LUA_WORDS:SQUIRREL_WORDS).contains(word);}

    private List<Token> originalTokens;
    private List<Statement> statements=new ArrayList<>();
    private final List<Scope> scopes=new ArrayList<>();
    private final List<Token> pending=new ArrayList<>();

    private LanguageSourceDocument(String source,boolean lua,boolean identifiers) {this.source=source;this.lua=lua;this.identifiers=identifiers;}
    static LanguageSourceDocument parse(String source,boolean lua) throws IOException {
        return parse(source,lua,false);
    }
    static LanguageSourceDocument parse(String source,boolean lua,boolean identifiers) throws IOException {
        var doc=new LanguageSourceDocument(source,lua,identifiers);
        var tokens=lex(source,lua);
        doc.originalTokens=List.copyOf(tokens);
        if(lua)doc.luaStatements(tokens);else doc.squirrelStatements(tokens);
        if(identifiers)doc.includeComments();
        doc.statements=List.copyOf(doc.statements);
        return doc;
    }
    private void includeComments()throws IOException{
        var complete=new ArrayList<Statement>();
        int cursor=0,line=1;
        for(var statement:statements){
            if(statement.start()>cursor)addGap(complete,cursor,statement.start(),line);
            complete.add(statement);
            for(int i=cursor;i<statement.end();i++)if(source.charAt(i)=='\n' || source.charAt(i)=='\r' && (i+1==source.length()||source.charAt(i+1)!='\n'))line++;
            cursor=statement.end();
        }
        if(cursor<source.length())addGap(complete,cursor,source.length(),line);
        if(complete.isEmpty())complete.add(new Statement(List.of(),"新增语句",line,source.length(),source.length(),"",List.of()));
        statements=complete;
    }
    private void addGap(List<Statement> target,int start,int end,int line)throws IOException{
        int cursor=start,currentLine=line;
        for(var token:lex(source.substring(start,end),lua)){
            int left=start+token.start(),right=start+token.end();
            addComment(target,cursor,left,currentLine);
            target.add(new Statement(List.of(),"语法分隔",line+token.line()-1,left,right,token.raw(),List.of()));
            cursor=right;currentLine=line+token.endLine()-1;
        }
        addComment(target,cursor,end,currentLine);
    }
    private void addComment(List<Statement> target,int start,int end,int line){
        while(start<end && Character.isWhitespace(source.charAt(start))){
            char c=source.charAt(start++);
            if(c=='\n' || c=='\r' && (start==end||source.charAt(start)!='\n'))line++;
        }
        while(end>start && Character.isWhitespace(source.charAt(end-1)))end--;
        if(start<end)target.add(new Statement(List.of(),"文件注释",line,start,end,source.substring(start,end),List.of()));
    }
    ScriptEdit editStatement(Statement entry,String next)throws IOException{
        parse(source.substring(0,entry.start())+next+source.substring(entry.end()),lua);
        return new ScriptEdit("编辑"+entry.role(),source,List.of(new ScriptEdit.Replacement(entry.start(),entry.end(),entry.source(),next)));
    }
    List<Statement> statements(){return statements;}
    List<Field> allFields(){return statements.stream().flatMap(s->s.fields().stream()).toList();}

    ScriptEdit edit(Field field,String entered) throws IOException {
        if(field.lexical()==Type.WORD && reserved(entered))throw new IOException("标识符不能使用语言保留字");
        String raw=field.prefix()+entered+field.suffix();
        var checked=lex(raw,lua);
        if(checked.size()!=1 || !checked.getFirst().raw().equals(raw) || checked.getFirst().type()!=field.lexical())
            throw new IOException("输入必须保持原来的字面值类型与字符串边界。");
        if(field.lexical()==Type.NUMBER && !numberKind(entered).equals(numberKind(field.value())))
            throw new IOException("请保留原生的十六进制、整数或浮点类型。");
        if(!lua && field.lexical()==Type.QUOTED && field.prefix().equals("'")
                && !entered.matches("(?s)(?:[^'\\\\]|\\\\(?:[abfnrtv0'\"\\\\]|x[\\da-fA-F]{1,4}|u[\\da-fA-F]{4}|U[\\da-fA-F]{8}))"))
            throw new IOException("Squirrel 单引号常量只容纳一个字符。");
        String old=source.substring(field.start(),field.end());
        if(!old.equals(field.prefix()+field.value()+field.suffix()))throw new IOException("原始字面值已变化。");
        var nextTokens=lex(source.substring(0,field.start())+raw+source.substring(field.end()),lua);
        if(nextTokens.size()!=originalTokens.size())throw new IOException("输入会改变相邻语句的词法边界。");
        for(int i=0;i<originalTokens.size();i++){
            var original=originalTokens.get(i);var next=nextTokens.get(i);
            String expected=original.start()==field.start()?raw:original.raw();
            if(original.type()!=next.type() || !expected.equals(next.raw()))
                throw new IOException("输入会改变相邻语句的词法边界。");
        }
        return new ScriptEdit("修改"+field.statement()+"中的"+field.type(),source,
                List.of(new ScriptEdit.Replacement(field.start(),field.end(),old,raw)));
    }
    private static String numberKind(String n){
        if(n.matches("[+-]?0[xX].+"))return "十六进制整数";
        return n.indexOf('.')>=0||n.indexOf('E')>=0||n.indexOf('e')>=0?"浮点数":"整数";
    }
    private static boolean unary(List<Token> tokens) {
        if(tokens.isEmpty())return true;
        String last=tokens.getLast().raw();
        return CONTINUATION.contains(last)||UNARY_PREFIX.contains(last);
    }
    private static List<Token> lex(String text,boolean lua) throws IOException {
        var tokens=new ArrayList<Token>();
        var number=NUMBER.matcher(text);
        int line=1;
        for(int i=0;i<text.length();){
            int start=i,firstLine=line;
            char ch=text.charAt(i);
            boolean trivia=false;Type type=Type.SYMBOL;
            if(ch=='\0' || ch==27)throw bad(line,"非文本脚本标记");
            if(Character.isWhitespace(ch)||ch=='\ufeff'){i++;trivia=true;}
            else if(lua && text.startsWith("--",i)){
                i+=2;int n=longOpen(text,i);
                if(n>=0)i=longEnd(text,i,n,line);else i=lineEnd(text,i);trivia=true;
            }else if(!lua && (text.startsWith("//",i)||ch=='#')){i=lineEnd(text,i);trivia=true;}
            else if(!lua && text.startsWith("/*",i)){
                int end=text.indexOf("*/",i+2);if(end<0)throw bad(line,"块注释没有结束");
                i=end+2;trivia=true;
            }else if(lua && ch=='[' && longOpen(text,i)>=0){i=longEnd(text,i,longOpen(text,i),line);type=Type.LONG;}
            else if(!lua && text.startsWith("@\"",i)) {
                i+=2;boolean closed=false;
                while(i<text.length()){
                    if(text.charAt(i++)!='"')continue;
                    if(i<text.length() && text.charAt(i)=='"')i++;
                    else {closed=true;break;}
                }
                if(!closed)throw bad(line,"原样字符串没有结束");
                type=Type.VERBATIM;
            }else if(ch=='\''||ch=='"'){
                i++;boolean closed=false;
                while(i<text.length()){
                    char c=text.charAt(i++);
                    if(c==ch){closed=true;break;}
                    if(c=='\\' && i<text.length()){
                        if(text.charAt(i++)=='\r' && i<text.length() && text.charAt(i)=='\n')i++;
                    }else if(c=='\r'||c=='\n')throw bad(line,"短字符串内出现未转义换行");
                }
                if(!closed)throw bad(line,"字符串没有结束");type=Type.QUOTED;
            }else if((Character.isDigit(ch)||ch=='.'||(ch=='+'||ch=='-')&&unary(tokens))
                    && number.region(i,text.length()).lookingAt()){
                i=number.end();type=Type.NUMBER;
            }else if(Character.isLetter(ch)||ch=='_'){
                i++;
                while(i<text.length()&&(Character.isLetterOrDigit(text.charAt(i))||text.charAt(i)=='_'))i++;
                String word=text.substring(start,i);
                type=word.equals("true")||word.equals("false")?Type.BOOLEAN:Type.WORD;
            }else{
                i++;
                if(i<text.length() && DOUBLE_SYMBOL.contains(text.substring(start,i+1)))i++;
            }
            for(int j=start;j<i;j++)if(text.charAt(j)=='\n'||text.charAt(j)=='\r'&&(j+1>=text.length()||text.charAt(j+1)!='\n'))line++;
            if(!trivia)tokens.add(new Token(text.substring(start,i),type,start,i,firstLine,line));
        }
        return tokens;
    }
    private static int lineEnd(String t,int i){while(i<t.length()&&t.charAt(i)!='\r'&&t.charAt(i)!='\n')i++;return i;}
    private static int longOpen(String t,int i){
        if(i>=t.length()||t.charAt(i)!='[')return -1;
        int j=i+1;while(j<t.length()&&t.charAt(j)=='=')j++;
        return j<t.length()&&t.charAt(j)=='['?j-i-1:-1;
    }
    private static int longEnd(String t,int i,int n,int line) throws IOException {
        String close="]"+"=".repeat(n)+"]";int last=t.indexOf(close,i+n+2);
        if(last<0)throw bad(line,"长字符串或长注释没有结束");return last+close.length();
    }
    private static IOException bad(int line,String hint){return new IOException("第 "+line+" 行："+hint+"。");}
    private void emit(){
        if(pending.isEmpty())return;
        Token first=pending.getFirst(),last=pending.getLast();
        String role=role(pending);
        var path=scopes.stream().map(Scope::label).toList();
        var fields=new ArrayList<Field>();
        for(var t:pending){
            if(t.type()==Type.WORD||t.type()==Type.SYMBOL)continue;
            String raw=t.raw(),pre="",post="",label=switch(t.type()){
                case NUMBER->numberKind(raw);case BOOLEAN->"布尔值";case LONG->"长字符串";case VERBATIM->"原样字符串";
                default->!lua&&raw.startsWith("'")?"字符常量":"字符串";};
            if(t.type()==Type.QUOTED){pre=raw.substring(0,1);post=pre;}
            if(t.type()==Type.VERBATIM){pre="@\"";post="\"";}
            if(t.type()==Type.LONG){int n=longOpen(raw,0);pre=raw.substring(0,n+2);post="]"+"=".repeat(n)+"]";}
            fields.add(new Field(String.join(" / ",path),role,label,raw.substring(pre.length(),raw.length()-post.length()),t.start(),t.end(),pre,post,t.type()));
        }
        if(identifiers)for(var token:pending)if(token.type()==Type.WORD && !reserved(token.raw()))
            fields.add(new Field(String.join(" / ",path),role,"标识符",token.raw(),token.start(),token.end(),"","",Type.WORD));
        statements.add(new Statement(path,role,first.line(),first.start(),last.end(),source.substring(first.start(),last.end()),fields));
        pending.clear();
    }
    private static String role(List<Token> ts){
        String first=ts.getFirst().raw();
        if(ts.stream().anyMatch(t->t.raw().equals("function")))return "函数定义";
        return switch(first){
            case "if","elseif","else","switch","case","default" -> "条件判断";
            case "for","foreach","while","do","repeat","until" -> "循环";
            case "return","yield" -> "返回";
            case "local","const" -> "局部声明";
            case "break","continue","throw" -> "控制语句";
            default -> ts.stream().anyMatch(t->t.raw().equals("=")||t.raw().equals("<-"))?"赋值":"表达式";};
    }
    private String scopeLabel(List<Token> head){
        if(head.isEmpty())return "代码块";
        var a=head.getFirst();var b=head.getLast();
        String shape=source.substring(a.start(),b.end()).replaceAll("\\s+"," ").strip();
        return shape.length()>72?shape.substring(0,69)+"…":shape;
    }
    private void push(String tag,String label,int line){scopes.add(new Scope(tag,label+" · "+line));}
    private void pop(String required,Token t) throws IOException {
        if(scopes.isEmpty() || required!=null && !scopes.getLast().tag().equals(required))
            throw bad(t.line(),"作用域结束标记不匹配");
        scopes.removeLast();
    }
    private boolean newline(Token t) {
        if(pending.isEmpty())return false;
        var last=pending.getLast();
        return t.line()>last.endLine() && !CONTINUATION.contains(last.raw()) && !CONTINUATION.contains(t.raw());
    }
    private static int delimiterDepth(String raw) {
        return switch(raw){case "(", "[","{" -> 1;case ")","]","}" -> -1;default -> 0;};
    }
    private void luaStatements(List<Token> tokens) throws IOException {
        int depth=0;
        for(int i=0;i<tokens.size();i++){
            var t=tokens.get(i);String w=t.raw();
            if(depth==0 && newline(t))emit();
            if(w.equals("function")){
                pending.add(t);int j=i+1;
                while(j<tokens.size()&&!tokens.get(j).raw().equals("("))pending.add(tokens.get(j++));
                if(j==tokens.size())throw bad(t.line(),"函数缺少参数列表");
                int nest=0;
                do{var a=tokens.get(j++);pending.add(a);nest+=delimiterDepth(a.raw());}while(j<tokens.size()&&nest>0);
                if(nest!=0)throw bad(t.line(),"函数参数未闭合");
                String label=scopeLabel(pending);emit();push("function",label,t.line());i=j-1;continue;
            }
            if(w.equals("end")){emit();pop(null,t);continue;}
            if(w.equals("elseif")||w.equals("else")){
                emit();pop("if",t);pending.add(t);
                if(w.equals("else")){emit();push("if","else",t.line());}
                continue;
            }
            if(w.equals("then")||w.equals("do")){
                pending.add(t);String label=scopeLabel(pending);emit();push(w.equals("then")?"if":"do",label,t.line());continue;
            }
            if(w.equals("repeat")){emit();pending.add(t);emit();push("repeat","repeat",t.line());continue;}
            if(w.equals("until")){emit();pop("repeat",t);pending.add(t);continue;}
            if(w.equals(";")&&depth==0){emit();continue;}
            pending.add(t);depth+=delimiterDepth(w);
            if(depth<0)throw bad(t.line(),"多余的表达式结束符");
        }
        finish(depth);
    }
    private void squirrelStatements(List<Token> tokens) throws IOException {
        int depth=0;
        for(int i=0;i<tokens.size();i++){
            var t=tokens.get(i);String w=t.raw();
            if(w.equals("{")){
                String label=scopeLabel(pending);emit();push("{",label,t.line());continue;
            }
            if(depth==0 && newline(t))emit();
            if(w.equals("}")){emit();pop("{",t);continue;}
            if(w.equals(";")&&depth==0){emit();continue;}
            pending.add(t);
            if(w.equals("(")||w.equals("["))depth++;
            if(w.equals(")")||w.equals("]"))depth--;
            if(depth<0)throw bad(t.line(),"多余的表达式结束符");
            if(depth==0 && w.equals(")") && Set.of("if","while","for","foreach","switch").contains(pending.getFirst().raw())
                    && i+1<tokens.size() && !tokens.get(i+1).raw().equals("{")) {
                emit();  // Make a one-line condition and its following statement independently selectable.
            }
        }
        finish(depth);
    }
    private void finish(int depth) throws IOException {
        emit();
        if(depth!=0 || !scopes.isEmpty())throw new IOException("语句存在尚未闭合的括号或代码块。");
    }
}
