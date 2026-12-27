package studio.pvf.intellij;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComboBox;
import studio.pvf.preview.CharacterAppearance;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.current;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.field;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.rendered;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;
import static studio.pvf.intellij.VisualDungeonWorkbenchSmoke.named;

/** Exercise native default equipment, action effects and CHR writeback on the mounted second chapter. */
final class ChapterTwoPlayerSmoke {
    static void run(PvfStudioFrame frame, ResourcePreviewPanel resources, GamePreviewPanel game, Path output) throws Exception {
        Path npk=Path.of(System.getProperty("pvf.preview.npk"));
        var rows=new ArrayList<String>();
        edt(()->{frame.setSize(1450,920);resources.scan(npk);return null;});
        await(()->resources.resources()!=null);
        for(String job:CharacterAppearance.JOBS) {
            String path="character/"+job+"/"+job+".chr";
            edt(()->{frame.openEntry(path);return null;});
            await(()->ready(frame)&&current(game)!=null&&current(game).appearance().job().equals(job)
                    &&rendered(game)!=null&&rendered(game).draws().stream().filter(d->d.prepared().image()!=null).count()>3);
            edt(()->{
                var model=current(game).appearance();
                check(model.wearing().containsKey("weapon")&&model.wearing().size()>=(job.equals("priest")?7:6),job+" missing defaults "+model.wearing());
                screenshot(frame,output.resolve("default-"+job+".png"));
                rows.add(job+"\t"+model.wearing()+"\t"+rendered(game).draws().stream().map(d->d.label()).toList());
                return null;
            });
            selectMotion(game,"简化移动");
            await(()->current(game)!=null && current(game).appearance().action().equals("simple move motion")
                    && rendered(game)!=null && rendered(game).draws().size()==1);
            edt(()->{game.seekMilliseconds(83);return null;});
            await(()->rendered(game)!=null && rendered(game).milliseconds()==83 && rendered(game).draws().size()==1
                    && rendered(game).draws().getFirst().layer().frameIndex()==1);
            edt(()->{
                rows.add(job+"\tsimple move motion\t83 ms\t"+rendered(game).draws().getFirst().layer().path());
                if(job.equals("mage"))screenshot(frame,output.resolve("mage-simple-move.png"));
                return null;
            });
            selectMotion(game,"待机");
            await(()->current(game)!=null && current(game).appearance().action().equals("waiting motion")
                    && rendered(game)!=null && rendered(game).draws().size()>3);
            if(job.equals("gunner")){
                selectMotion(game,"gaebolgpunch.ani");
                await(()->current(game)!=null&&current(game).boundSkill().equals("skill/gunner/gaebolgpunch.skl"));
                edt(()->{game.seekMilliseconds(220);return null;});
                await(()->rendered(game)!=null&&rendered(game).milliseconds()==220&&rendered(game).draws().stream().anyMatch(d->d.label().equals("gaebolgpunch")));
                edt(()->{screenshot(frame,output.resolve("gunner-switch.png"));return null;});
            }
        }
        var edit=new ResourceDesignSmoke.Case("character","character/fighter/fighter.chr","1",2,"40","41","角色定义");
        edt(()->{frame.openEntry(edit.path());return null;});
        await(()->current(game)!=null&&current(game).appearance().job().equals("fighter")&&ready(frame));
        selectMotion(game,"blockbuster.ani");
        await(()->bound(game)&&current(game).animationSources().stream().filter(s->s.contains("/effect/animation/blockbuster")).count()==3);
        edt(()->{game.seekMilliseconds(220);return null;});
        await(()->rendered(game)!=null&&rendered(game).milliseconds()==220&&rendered(game).draws().stream().anyMatch(d->d.label().equals("blockbusterglow")));
        edt(()->{
            rows.add("brick\t"+current(game).boundSkill()+"\t"+rendered(game).draws().stream().map(d->d.label()).toList());
            screenshot(frame,output.resolve("bound-action.png"));button(game,"打开关联技能").doClick();return null;
        });
        var tabs=edt(()->components(frame,EditorTabs.class).getFirst());
        await(()->tabs.getToolTipTextAt(tabs.getSelectedIndex()).startsWith("skill/fighter/blockbuster.skl [")&&bound(game)
                &&rendered(game)!=null&&ready(frame));
        edt(()->{game.seekMilliseconds(220);return null;});
        await(()->rendered(game)!=null&&rendered(game).milliseconds()==220);
        edt(()->{screenshot(frame,output.resolve("bound-skill.png"));return null;});
        ResourceDesignSmoke.editCase(frame,edit,false,false,List.of(),false);
        var exported=output.resolve("edited.pvf");
        ResourceDesignSmoke.export(frame,exported);
        var reopened=ResourceDesignSmoke.open(exported,output.resolve("fresh-workspace"));
        try {
            var preview=(ResourcePreviewPanel)field(reopened,"preview");
            edt(()->{reopened.setSize(1450,920);preview.scan(npk);return null;});
            await(()->preview.resources()!=null);
            ResourceDesignSmoke.openTree(reopened,edit);
            var again=(GamePreviewPanel)field(reopened,"gamePreview");
            await(()->ResourceDesignSmoke.visibleTable(reopened,edit)!=null&&current(again)!=null&&rendered(again)!=null
                    &&rendered(again).draws().size()>3);
            edt(()->{
                var table=ResourceDesignSmoke.visibleTable(reopened,edit);
                var value=String.valueOf(table.getValueAt(edit.rowIn(table),edit.col()));
                check(value.equals(edit.after()),"CHR export reopened with "+value);
                rows.add(edit.path()+"\t"+table.getValueAt(edit.rowIn(table),1)+"\t"+edit.before()+" -> "+value);
                screenshot(reopened,output.resolve("reopened-character.png"));return null;
            });
        } finally { ResourceDesignSmoke.close(reopened); }
        Files.write(output.resolve("verified.tsv"),rows);
    }
    private static boolean ready(PvfStudioFrame frame){return frame.isEnabled()&&button(frame,"打开 PVF…").isEnabled();}
    private static boolean bound(GamePreviewPanel game){
        return current(game)!=null&&current(game).boundSkill().equals("skill/fighter/blockbuster.skl");
    }
    private static void selectMotion(GamePreviewPanel game,String file)throws Exception {
        edt(()->{
            JComboBox<?> actions=named(game,"game-action",JComboBox.class);
            for(int i=0;i<actions.getItemCount();i++)if(actions.getItemAt(i).toString().toLowerCase(java.util.Locale.ROOT).contains(file)){
                actions.setSelectedIndex(i);return null;
            }
            throw new AssertionError("CHR missing motion "+file);
        });
    }
}
