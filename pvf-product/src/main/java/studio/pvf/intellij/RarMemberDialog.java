package studio.pvf.intellij;

import studio.pvf.workspace.TextCodec;
import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.Component;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;

/** Plain text and byte views are two alternative edits of the same independently checked member. */
final class RarMemberDialog {
    private RarMemberDialog(){}
    static byte[] edit(Component parent,String title,byte[] original,Charset fallback)throws IOException{
        var tabs=new JTabbedPane();tabs.setName("rar-member-views");
        var binary=new JTextArea(HexFormat.ofDelimiter(" ").formatHex(original),16,70);binary.setLineWrap(true);
        binary.setName("rar-member-hex");
        var text=new JTextArea(16,70);text.setName("rar-member-text");
        var candidates=new LinkedHashSet<Charset>();
        candidates.addAll(List.of(StandardCharsets.UTF_8,fallback,Charset.forName("MS949"),Charset.forName("GBK"),Charset.forName("Big5"),Charset.forName("windows-1252")));
        var readable=new java.util.LinkedHashMap<Charset,String>();
        for(var cs:candidates)try{
            String decoded=TextCodec.decode(original,cs);
            if(decoded.chars().noneMatch(c->c<32&&c!='\r'&&c!='\n'&&c!='\t'))readable.put(cs,decoded);
        }catch(java.nio.charset.CharacterCodingException invalid){}
        var encoding=new JComboBox<>(readable.keySet().toArray(Charset[]::new));
        if(!readable.isEmpty()){
            var body=new JPanel(new BorderLayout());body.add(encoding,BorderLayout.NORTH);
            var previous=new Charset[]{(Charset)encoding.getSelectedItem()};
            text.setText(readable.get(previous[0]));text.setCaretPosition(0);
            encoding.addActionListener(e->{
                var selected=(Charset)encoding.getSelectedItem();if(selected.equals(previous[0]))return;
                if(!text.getText().equals(readable.get(previous[0]))){encoding.setSelectedItem(previous[0]);return;}
                previous[0]=selected;text.setText(readable.get(selected));text.setCaretPosition(0);
            });
            body.add(new JScrollPane(text));tabs.addTab("正文",body);
        }
        tabs.addTab("十六进制",new JScrollPane(binary));
        while(JOptionPane.showConfirmDialog(parent,tabs,title,JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION){
            try{
                if(!readable.isEmpty()&&tabs.getSelectedIndex()==0)return TextCodec.encode(text.getText(),(Charset)encoding.getSelectedItem());
                return HexFormat.of().parseHex(binary.getText().replaceAll("\\s+",""));
            }catch(IllegalArgumentException|java.nio.charset.CharacterCodingException invalid){
                JOptionPane.showMessageDialog(parent,"请检查选中页的文字编码或十六进制字节。",title,JOptionPane.WARNING_MESSAGE);
            }
        }
        return null;
    }
}
