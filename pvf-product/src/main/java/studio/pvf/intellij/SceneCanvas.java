package studio.pvf.intellij;

import studio.pvf.preview.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;

class SceneCanvas extends JPanel {
    interface Interaction {
        void press(Point2D point,boolean cycle); void drag(Point2D point); void release(Point2D point); void cancel();
        void paint(Graphics2D g);
        default void escape(){cancel();}
    }
    String sceneSourcePath,sceneSourceText;
    boolean matchesSource(studio.pvf.sceneedit.MapDocument model){return scene==null||model.path().equals(sceneSourcePath)&&model.source().text().equals(sceneSourceText);}
    Interaction interaction;
    final PlacementPreview placements=new PlacementPreview();
    ScenePreview.Rendered displayedScene(){return placements.display(scene);}
    Runnable cancelRoomEdit;
    boolean roomMode, studioStage, inspectAlpha, blankFrame, stillImage;
    String frameHint(){
        if(!blankFrame || !studioStage || !error.isEmpty())return "";
        var layers=scene!=null?scene.combatLayers():frameBoxes==null?java.util.List.<CombatDebug.Layer>of():java.util.List.of(frameBoxes);
        boolean attacks=layers.stream().anyMatch(l->!l.frame().attack().isEmpty());
        boolean hurt=layers.stream().anyMatch(l->!l.frame().hurt().isEmpty());
        if(attackBoxes&&attacks || hurtBoxes&&hurt)return "";
        if(attacks||hurt)return "当前帧无贴图，勾选「"+(attacks?"攻击框":"受击框")+"」查看范围";
        return "当前帧无贴图";
    }
    java.util.function.Consumer<Graphics2D> roomOverlay;
    boolean roomLoading(){return roomMode&&roomOverlay==null;}
    Runnable viewChanged=() -> {};
    java.util.function.Consumer<AnimationLayer> pickLayer;
    AnimationLayer highlightedLayer;
    private boolean spacePan,editingGesture;
    PreviewRenderer.Prepared prepared; ScenePreview.Rendered scene;
    CombatDebug.Layer frameBoxes;
    boolean attackBoxes, hurtBoxes;
    SceneCamera camera;
    Rectangle2D world; String error = ""; int zoom;
    boolean overlay, markers, clientViewport; double panX, panY, freeZoom; Point drag;
    SceneCanvas() {
        setFocusable(true);
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("pressed SPACE"),"pan-start");
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("released SPACE"),"pan-stop");
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ESCAPE"),"cancel-gesture");
        getActionMap().put("pan-start",new AbstractAction(){public void actionPerformed(ActionEvent e){spacePan=true;}});
        getActionMap().put("pan-stop",new AbstractAction(){public void actionPerformed(ActionEvent e){spacePan=false;}});
        getActionMap().put("cancel-gesture",new AbstractAction(){public void actionPerformed(ActionEvent e){if(interaction!=null)interaction.escape();else if(cancelRoomEdit!=null)cancelRoomEdit.run();editingGesture=false;repaint();}});
        setPreferredSize(new Dimension(400, 360)); setToolTipText("拖动平移，滚轮缩放");
        MouseAdapter mouse = new MouseAdapter() {
            private Point selectionPress;
            @Override public void mouseClicked(MouseEvent event) {
                if(!roomMode && interaction==null && SwingUtilities.isLeftMouseButton(event) && event.getClickCount()==2){
                    resetView(); repaint(); viewChanged.run();
                }
            }
            @Override public void mousePressed(MouseEvent event) {
                selectionPress=null;
                if(roomLoading())return;
                requestFocusInWindow();
                if(usingClient()&&!clientBounds(view().scale()).contains(event.getPoint()))return;
                if(interaction!=null&&!spacePan&&SwingUtilities.isLeftMouseButton(event)) {
                    editingGesture=true; interaction.press(event.getPoint(),event.isAltDown()); return;
                }
                if (!SwingUtilities.isLeftMouseButton(event)&&!SwingUtilities.isMiddleMouseButton(event))return;
                if(!roomMode&&interaction==null && !spacePan && SwingUtilities.isLeftMouseButton(event) && pickLayer!=null)
                    selectionPress=event.getPoint();
                drag = event.getPoint(); setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            }
            @Override public void mouseReleased(MouseEvent event) {
                if(editingGesture&&interaction!=null)interaction.release(event.getPoint()); editingGesture=false;
                if(selectionPress!=null && selectionPress.distance(event.getPoint())<3 && pickLayer!=null){
                    var layer=layerAt(event.getPoint());
                    if(layer!=null)pickLayer.accept(layer);
                }
                selectionPress=null;
                drag = null; setCursor(Cursor.getDefaultCursor()); viewChanged.run();
            }
            @Override public void mouseDragged(MouseEvent event) {
                if(editingGesture&&interaction!=null){interaction.drag(event.getPoint());return;}
                if (drag == null) return;
                if(selectionPress!=null && selectionPress.distance(event.getPoint())>=3)selectionPress=null;
                if (usingClient()) camera.move((drag.x - event.getX()) / view().scale(), (drag.y - event.getY()) / view().scale());
                else { panX += event.getX() - drag.x; panY += event.getY() - drag.y; }
                drag = event.getPoint(); repaint();
            }
            @Override public void mouseMoved(MouseEvent event) {
                View view = view();
                if (usingClient() && !clientBounds(view.scale()).contains(event.getPoint())) { setToolTipText("客户端视口外；在边框内拖动移动相机"); return; }
                double x = (event.getX() - view.x() - (usingClient() ? 0 : panX)) / view.scale(),
                        y = (event.getY() - view.y() - (usingClient() ? 0 : panY)) / view.scale();
                var scene=displayedScene();
                String entity = scene == null ? "" : scene.entityAt(x, y);
                String grid = scene != null && overlay ? scene.collisionAt(x, y) : "";
                String tooltip = entity + (!entity.isEmpty() && !grid.isEmpty() ? "；" : "") + grid;
                setToolTipText(tooltip.isEmpty() ? usingClient() ? "拖动相机，到达地图边界后停止；滚轮缩放视口" : "拖动平移，滚轮缩放" : tooltip);
            }
            @Override public void mouseWheelMoved(MouseWheelEvent event) {
                View old = view();
                if (usingClient()) {
                    if (!clientBounds(old.scale()).contains(event.getPoint())) return;
                    freeZoom = Math.max(.02, Math.min(8, old.scale() * Math.pow(1.2, -event.getPreciseWheelRotation()))); repaint(); viewChanged.run(); return;
                }
                double wx = (event.getX() - old.x() - panX) / old.scale(), wy = (event.getY() - old.y() - panY) / old.scale();
                freeZoom = Math.max(.02, Math.min(8, old.scale() * Math.pow(1.2, -event.getPreciseWheelRotation())));
                View current = view(); panX = event.getX() - current.x() - wx * current.scale();
                panY = event.getY() - current.y() - wy * current.scale(); repaint();viewChanged.run();
            }
        };
        addMouseListener(mouse); addMouseMotionListener(mouse); addMouseWheelListener(mouse);
    }
    AnimationLayer layerAt(Point2D point) {
        if(scene==null || usingClient()&&!clientBounds(view().scale()).contains(point))return null;
        var draws=scene.draws();
        for(int i=draws.size()-1;i>=0;i--){
            var draw=draws.get(i);
            if(draw.layer()==null || draw.opacity()<=0)continue;
            var worldPoint=viewToWorld(point,draw.scroll());
            double x=worldPoint.getX()-draw.x(), y=worldPoint.getY()-draw.y();
            if(draw.contains(x,y))return draw.layer();
        }
        return null;
    }
    void resetView() { panX = 0; panY = 0; freeZoom = 0; drag = null; if (camera != null) camera.reset(); }
    Point2D worldToView(double x,double y,double scroll) {
        View v=view(); double originX;
        if(usingClient())originX=clientBounds(v.scale()).x-SceneCamera.layerOffset(camera.position().x,scroll)*v.scale();
        else originX=v.x()+panX*scroll-(scene==null||scene.cameraLimits()==null?0:scene.cameraLimits().maxX()/2.0)*(scroll-1)*v.scale();
        return new Point2D.Double(originX+x*v.scale(),v.y()+(usingClient()?0:panY)+y*v.scale());
    }
    Point2D viewToWorld(Point2D point,double scroll) {
        Point2D origin=worldToView(0,0,scroll); double scale=view().scale();
        return new Point2D.Double((point.getX()-origin.getX())/scale,(point.getY()-origin.getY())/scale);
    }
    boolean usingClient() { return clientViewport && scene != null && scene.cameraLimits() != null && camera != null; }
    Rectangle clientBounds(double scale) {
        int width = Math.max(1, (int) Math.round(SceneCamera.WIDTH * scale)), height = Math.max(1, (int) Math.round(SceneCamera.HEIGHT * scale));
        return new Rectangle((getWidth() - width) / 2, (getHeight() - height) / 2, width, height);
    }
    boolean magnified(){return !usingClient() && view().scale()>=1;}
    private View view() {
        double scale = freeZoom > 0 ? freeZoom : new double[]{1, .25, .5, 1, 2, 4}[zoom];
        double ox = getWidth() / 2.0, oy = getHeight() * .72;
        if (world != null && (scene != null || zoom == 0 || freeZoom > 0)) {
            if (zoom == 0 && freeZoom == 0) scale = Math.min(4,
                    Math.min(Math.max(1, getWidth() - 40) / (usingClient() ? SceneCamera.WIDTH : Math.max(1, world.getWidth())),
                            Math.max(1, getHeight() - 40) / (usingClient() ? SceneCamera.HEIGHT : Math.max(1, world.getHeight()))));
            ox = getWidth() / 2.0 - world.getCenterX() * scale;
            oy = getHeight() / 2.0 - world.getCenterY() * scale;
        }
        if (usingClient()) {
            Rectangle viewport = clientBounds(scale); Point position = camera.position();
            ox = viewport.x - position.x * scale; oy = viewport.y - position.y * scale;
        }
        return new View(ox, oy, scale);
    }
    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics); Graphics2D g = (Graphics2D) graphics.create();
        try {
            if(roomMode){
                g.setPaint(new GradientPaint(0,0,new Color(20,34,48),0,getHeight(),new Color(14,24,35)));
                g.fillRect(0,0,getWidth(),getHeight());
                if(roomLoading()){
                    String message=error.isBlank()?"正在读取房间…":error;
                    g.setColor(new Color(170,195,215));
                    g.drawString(message,Math.max(12,(getWidth()-g.getFontMetrics().stringWidth(message))/2),getHeight()/2);
                    return;
                }
            }else if(studioStage && !inspectAlpha && (stillImage || sceneSourcePath!=null
                    && (sceneSourcePath.endsWith(".til")||sceneSourcePath.endsWith(".map")||sceneSourcePath.endsWith(".ui")||sceneSourcePath.endsWith(".ui.bk")))){
                g.setColor(new Color(17,27,39));g.fillRect(0,0,getWidth(),getHeight());
            }else if(studioStage && !inspectAlpha && !usingClient()){
                View position=view();
                boolean emitter=sceneSourcePath!=null && studio.pvf.preview.ParticleScript.isResourcePath(sceneSourcePath) && world!=null;
                var origin=emitter?worldToView(world.getCenterX(),world.getCenterY(),1):worldToView(0,0,1);
                GamePreviewPainter.paintStage(g,getWidth(),getHeight(),origin.getX(),origin.getY(),position.scale());
            }else for (int y = 0; y < getHeight(); y += 16) for (int x = 0; x < getWidth(); x += 16) {
                g.setColor(((x / 16 + y / 16) & 1) == 0 ? new Color(54, 57, 62) : new Color(63, 66, 72));
                g.fillRect(x, y, 16, 16);
            }
            View view = view();
            var scene=displayedScene();
            if (scene != null) {
                if (usingClient()) {
                    Rectangle viewport = clientBounds(view.scale()); Point position = camera.position();
                    g.setColor(new Color(0, 0, 0, 100)); g.fillRect(0, 0, getWidth(), getHeight());
                    scene.paintClient(g, viewport, view.scale(), position, overlay, markers);
                    // Draw after the scene using the canvas clip, so scene clipping cannot hide the frame.
                    g.setStroke(new BasicStroke(1)); g.setColor(new Color(15, 20, 27));
                    g.drawRect(viewport.x - 2, viewport.y - 2, viewport.width + 3, viewport.height + 3);
                    g.setColor(new Color(125, 195, 250)); g.drawRect(viewport.x - 1, viewport.y - 1, viewport.width + 1, viewport.height + 1);
                    String label = "客户端视口 640×480 · 相机 " + position.x + "/" + camera.limits().maxX() + ", " + position.y + "/" + camera.limits().maxY();
                    g.drawString(label, Math.max(6, viewport.x), Math.max(14, viewport.y - 6));
                } else scene.paint(g, new Rectangle(0, 0, getWidth(), getHeight()), view.x(), view.y(), view.scale(), panX, panY, overlay, markers);
            }
            else {
                if(!studioStage || inspectAlpha){
                    g.setColor(new Color(140, 147, 158, 120));
                    g.drawLine(0, (int) (view.y() + panY), getWidth(), (int) (view.y() + panY));
                    g.drawLine((int) (view.x() + panX), 0, (int) (view.x() + panX), getHeight());
                }
                if (prepared != null) prepared.paint(g, view.x() + panX, view.y() + panY, view.scale());
            }
            if (attackBoxes || hurtBoxes) {
                var boxes = (Graphics2D) g.create();
                try {
                    if (usingClient()) boxes.clip(clientBounds(view.scale()));
                    if (scene != null) {
                        for (var layer : scene.combatLayers()) paintBoxes(boxes,layer,view.scale());
                    } else if (frameBoxes != null) paintBoxes(boxes,frameBoxes,view.scale());
                } finally { boxes.dispose(); }
            }
            if(scene!=null && highlightedLayer!=null){
                for(var draw:scene.draws())if(highlightedLayer.equals(draw.layer())){
                    var b=draw.prepared().bounds(draw.mirrored());
                    var p=worldToView(draw.x()+b.getX(),draw.y()+b.getY(),draw.scroll());
                    g.setColor(new Color(118,195,253));
                    g.draw(new Rectangle2D.Double(p.getX()-1,p.getY()-1,b.getWidth()*view.scale()+2,b.getHeight()*view.scale()+2));
                    break;
                }
            }
            if(roomOverlay!=null){
                if(usingClient())g.clip(clientBounds(view.scale()));
                roomOverlay.accept(g);
            }
            if(interaction!=null)interaction.paint(g);
            if (!error.isEmpty()) { g.setColor(Color.LIGHT_GRAY); g.drawString(error, 16, 28); }
            String hint=frameHint();
            if(!hint.isBlank()){
                g.setColor(new Color(196,212,228));
                g.drawString(hint,Math.max(6,(getWidth()-g.getFontMetrics().stringWidth(hint))/2),Math.max(20,getHeight()/2-10));
            }
        } finally { g.dispose(); }
    }
    private void paintBoxes(Graphics2D g, CombatDebug.Layer layer, double scale) {
        var origin = worldToView(0,0,layer.scroll());
        CombatDebug.paintOverlay(g,layer.volumes(attackBoxes,hurtBoxes),origin.getX(),origin.getY(),scale);
    }
    private record View(double x, double y, double scale) {}
}
