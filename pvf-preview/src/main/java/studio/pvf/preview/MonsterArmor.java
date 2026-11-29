package studio.pvf.preview;

import java.util.List;

/** Per-actor outline and hit event, sampled from the currently visible ANI tree. */
final class MonsterArmor {
    static final String CONTOUR="组合霸体轮廓", HIT_MASK="霸体受击抖动";
    static final String HIT_ANI="common/commoneffect/animation/superarmordamage.ani";
    static final String HIT_PTL="common/commoneffect/particle/superarmor_damage_particle.ptl";
    static final int HIT_DURATION=600;

    record State(boolean permanent,boolean onAttack) {
        static State read(String text) {
            boolean permanent=false,onAttack=false;
            for(var s:ResourceScript.sections(text)){
                if(s.tag().equals("category"))permanent=s.values().stream().anyMatch(v->SceneScript.flag(v).equals("full-superarmor"));
                if(s.tag().equals("superarmor on attack")&&!s.values().isEmpty())onAttack=!s.values().get(0).equals("0");
            }
            return new State(permanent,onAttack);
        }
    }

    record Style(double bodyExpansion,int color,boolean hit,int dx,int dy) {
        static Style at(long sceneTime,long authoredElapsed,long hitAge){
            double expansion=Act1SuperArmor.outlineExpansion(authoredElapsed);
            if(hitAge<0 || hitAge>=HIT_DURATION)
                return new Style(expansion,Act1SuperArmor.outlineColor(sceneTime),false,0,0);
            // Native hit rendering picks one of the eight directions per draw. Stable samples allow replay and seek.
            int tick=(int)(hitAge/16);
            int direction=(tick*5+3)&7;
            if(direction>=4)direction++;
            return new Style(expansion,(tick&1)==0?0xffffffff:0xffff0000,true,
                    (direction/3-1)*5,(direction%3-1)*5);
        }
        PreviewRenderer.Prepared mask(NpkResources.Sprite s,ResourceScript.Frame frame,boolean body){
            var named=new NpkResources.Sprite(s.image(),s.x(),s.y(),s.canvasWidth(),s.canvasHeight(),s.pack(),
                    hit?HIT_MASK:CONTOUR,s.requestedFrame(),s.resolvedFrame());
            return PreviewRenderer.colorMask(body?frame.expanded(bodyExpansion):frame,named,color,hit?"NONE":"LINEARDODGE");
        }
        void add(List<ScenePreview.Draw> out,PreviewRenderer.Prepared prepared,ScenePreview.Draw layer,int firstOrder,
                 ResourceScript.Frame frame,boolean body){
            double sx=frame.scaleX()+(body?bodyExpansion:0),sy=frame.scaleY()+(body?bodyExpansion:0);
            if(hit){addAt(out,prepared,layer,firstOrder,sx,sy,dx,dy);return;}
            for(int y=-1;y<=1;y++)for(int x=-1;x<=1;x++)
                if(x!=0||y!=0)addAt(out,prepared,layer,firstOrder,sx,sy,x,y);
        }
        private static void addAt(List<ScenePreview.Draw> out,PreviewRenderer.Prepared prepared,ScenePreview.Draw layer,
                                  int firstOrder,double sx,double sy,int dx,int dy){
            out.add(new ScenePreview.Draw(prepared,layer.x()+dx,layer.y()+dy,layer.scroll(),false,sx,sy,layer.mirrored(),
                    1,layer.stage(),layer.depth(),firstOrder,0,layer.source()));
        }
    }
}
