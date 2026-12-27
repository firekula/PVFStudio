package studio.pvf.intellij;

import studio.pvf.preview.GameScript;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

final class IncomingReferencesDialog extends JDialog {
    private final AtomicBoolean closed=new AtomicBoolean();
    private final DefaultListModel<IncomingReferences.Hit> rows=new DefaultListModel<>();
    private final JList<IncomingReferences.Hit> list=new JList<>(rows);
    private final JLabel status=new JLabel("正在读取同包引用…");
    IncomingReferencesDialog(JFrame owner,String target,Set<String> paths,GameScript.Lookup lookup,Executor worker,
                             Consumer<IncomingReferences.Hit> navigate) {
        super(owner,"查找引用 · "+target,false);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        var open=new JButton("打开引用位置");
        list.setName("incoming-reference-results");
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        open.setEnabled(false);
        list.addListSelectionListener(e->open.setEnabled(list.getSelectedValue()!=null));
        open.addActionListener(e->{var hit=list.getSelectedValue();if(hit!=null)navigate.accept(hit);});
        list.addMouseListener(new MouseAdapter(){
            public void mouseClicked(MouseEvent e){if(e.getClickCount()==2)open.doClick();}
        });
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,0),"open");
        list.getActionMap().put("open",new AbstractAction(){public void actionPerformed(ActionEvent e){open.doClick();}});
        var footer=new JPanel(new BorderLayout(8,0));
        footer.add(status);footer.add(open,BorderLayout.EAST);
        var content=new JPanel(new BorderLayout(4,6));
        content.setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
        content.add(new JLabel(target),BorderLayout.NORTH);content.add(new JScrollPane(list));content.add(footer,BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().registerKeyboardAction(e->dispose(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        setSize(890,480);setLocationRelativeTo(owner);
        worker.execute(()->{
            try {
                var result=IncomingReferences.scan(target,paths,lookup,closed::get,count->{
                    if((count-1)%1024==0)SwingUtilities.invokeLater(()->{
                        if(!closed.get())status.setText("正在查找引用    "+count+" / "+paths.size());
                    });
                });
                SwingUtilities.invokeLater(()->{
                    if(closed.get())return;
                    rows.addAll(result.hits());
                    if(!rows.isEmpty())list.setSelectedIndex(0);
                    status.setText(rows.size()+" 处引用    已检查 "+result.scanned()+" 个文件    跳过 "+result.skipped()+" 个"
                            +(result.incompleteIds()?"    部分编号引用未能核对":"")+(result.limited()?"    已达显示上限":""));
                });
            } catch(Exception failure){
                SwingUtilities.invokeLater(()->{if(!closed.get())status.setText("读取失败    "+failure.getMessage());});
            }
        });
    }
    @Override public void dispose(){closed.set(true);super.dispose();}
}
