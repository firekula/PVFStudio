package studio.pvf.preview;

import java.awt.*;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.image.*;
import java.util.List;

/** Sum LINEARDODGE contributions at game resolution before magnifying the particle plane. */
public final class ParticleLight {
    private final BufferedImage light,mask;
    private final Rectangle area;
    private ParticleLight(BufferedImage light,BufferedImage mask,Rectangle area){
        this.light=light;this.mask=mask;this.area=area;
    }
    static ParticleLight prepare(List<ScenePreview.Draw> draws){
        if(draws.size()<8)return null;
        Rectangle area=null;
        long cost=0;
        for(var d:draws){
            var p=d.prepared();
            if(d.repeat() || d.scroll()!=1 || !(p.effect().equals("LINEARDODGE")||p.effect().equals("NONE"))
                    || p.image().getType()!=BufferedImage.TYPE_INT_ARGB)return null;
            var b=p.bounds(d.mirrored());
            var r=new java.awt.geom.Rectangle2D.Double(d.x()+b.getX(),d.y()+b.getY(),b.getWidth(),b.getHeight()).getBounds();
            area=area==null?r:area.union(r);
            if(area.width>2048||area.height>2048||(long)area.width*area.height>524288)return null;
            cost+=(long)r.width*r.height;
            if(cost>8000000)return null;
        }
        if(area.isEmpty() || cost<area.width*3L*area.height)return null;
        var light=new BufferedImage(area.width,area.height,BufferedImage.TYPE_INT_RGB);
        var mask=new BufferedImage(area.width,area.height,BufferedImage.TYPE_INT_ARGB);
        int[] coverage=((DataBufferInt)mask.getRaster().getDataBuffer()).getData();
        int[] out=((DataBufferInt)light.getRaster().getDataBuffer()).getData();
        for(var d:draws){
            var p=d.prepared();
            boolean additive=p.effect().equals("LINEARDODGE");
            var src=p.image();
            var raster=src.getRaster();
            var buffer=(DataBufferInt)raster.getDataBuffer();
            var sm=(SinglePixelPackedSampleModel)raster.getSampleModel();
            int base=buffer.getOffset()+sm.getOffset(-raster.getSampleModelTranslateX(),-raster.getSampleModelTranslateY());
            int[] pixels=buffer.getData();
            var bounds=p.bounds(d.mirrored());
            java.awt.geom.AffineTransform inv;
            try{inv=(d.mirrored()?p.mirroredTransform():p.transform()).createInverse();}
            catch(NoninvertibleTransformException skip){continue;}
            int left=Math.max(area.x,(int)Math.floor(d.x()+bounds.getMinX())),right=Math.min(area.x+area.width,(int)Math.ceil(d.x()+bounds.getMaxX()));
            int top=Math.max(area.y,(int)Math.floor(d.y()+bounds.getMinY())),bottom=Math.min(area.y+area.height,(int)Math.ceil(d.y()+bounds.getMaxY()));
            double du=inv.getScaleX(),dv=inv.getShearY(),start=left+.5-d.x();
            int stride=sm.getScanlineStride(),w=src.getWidth(),h=src.getHeight();
            for(int j=top;j<bottom;j++){
                double u=start*du+(j+.5-d.y())*inv.getShearX()+inv.getTranslateX();
                double v=start*dv+(j+.5-d.y())*inv.getScaleY()+inv.getTranslateY();
                int pos=(j-area.y)*area.width+left-area.x;
                for(int i=left;i<right;i++,pos++,u+=du,v+=dv){
                    if(u<0||v<0||u>=w||v>=h)continue;
                    int pixel=pixels[base+(int)v*stride+(int)u];
                    int alpha=(int)((pixel>>>24)*d.opacity());
                    if(alpha==0)continue;
                    int prev=out[pos];
                    if(!additive){
                        // Source-over attenuates the background and all prior light equally.
                        int k=255-alpha;
                        coverage[pos]=(alpha+(coverage[pos]>>>24)*k/255)<<24;
                        prev=(((prev>>16&255)*k/255)<<16)|(((prev>>8&255)*k/255)<<8)|(prev&255)*k/255;
                    }
                    out[pos]=AdditiveComposite.blendOpaque(pixel,prev,alpha);
                }
            }
        }
        return new ParticleLight(light,mask,area);
    }

    boolean paint(Graphics2D g,double x,double y,double zoom){
        if(zoom<1 || g.getDeviceConfiguration().getColorModel().hasAlpha())return false;
        var layer=(Graphics2D)g.create();
        try{
            layer.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            layer.translate(x+area.x*zoom,y+area.y*zoom);
            layer.scale(zoom,zoom);
            layer.drawImage(mask,0,0,null);
            layer.setComposite(AdditiveComposite.INSTANCE);
            layer.drawImage(light,0,0,null);
        }finally{layer.dispose();}
        return true;
    }
}
