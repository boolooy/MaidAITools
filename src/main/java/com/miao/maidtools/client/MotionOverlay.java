package com.miao.maidtools.client;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.miao.maidtools.MaidAiToolsMod;
import com.miao.maidtools.MotionSignal;
import com.miao.maidtools.MaidExpression;
import com.miao.maidtools.MaidMotion;
import com.miao.maidtools.ContactPose;
import com.miao.maidtools.FullBodyPose;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/** Keep the model reusable by other entities, including on exceptional render exits. */
public final class MotionOverlay implements AutoCloseable {
    private record Original(AnimatedGeoBone bone,float x,float y,float z) {}
    private final List<Original> saved=new ArrayList<>(30);
    private record Shape(AnimatedGeoBone bone,float x,float y,float z,float sx,float sy,float sz) {}
    private final List<Shape> shapes=new ArrayList<>(12);
    private record Edge(Vector3f vector,float y) {}
    private List<Edge> edges;
    // Each brow is one bone but has two adjacent cuboids. Slope the small outer
    // segment down and the long inner segment up towards their shared crest.
    private void arch(AnimatedGeoBone brow,double amount){
        if(amount<=0)return;
        var mesh=brow.geoBone().cubes();
        if(mesh.getCubeCount()!=2)return;
        if(edges==null) edges=new ArrayList<>(8);
        for(int i=0;i<2;i++) {
            var origin=mesh.position(i);var width=mesh.dx(i);
            float span=Math.abs(width.x)*16;
            if(span<.9f || span>2.1f)continue;
            boolean outer=span<1.5f;
            double slope=(outer?-.35:.30)*Math.signum(origin.x+width.x*.5);
            edges.add(new Edge(origin,origin.y));edges.add(new Edge(width,width.y));
            origin.y+=(float)(amount*((outer?.01:0)/16.0-slope*width.x*.5));
            width.y+=(float)(amount*slope*width.x);
        }
    }
    private static final String[] MOUTHS={"weixiao","xiao","jingya","kongju"};
    private void save(AnimatedGeoBone b){
        shapes.add(new Shape(b,b.getPositionX(),b.getPositionY(),b.getPositionZ(),b.getScaleX(),b.getScaleY(),b.getScaleZ()));
    }
    private void expression(AnimatedGeoModel model,MaidExpression face,double t,boolean solo){
        float weight=(float)MaidExpression.weight(t);
        if(weight<=0) return;
        var bones=model.bones();
        if(weight>.28f && bones.containsKey(face.mouth)) for(String name:MOUTHS){
            var mouth=bones.get(name); if(mouth==null)continue;
            save(mouth);
            // Mouth meshes are normally tucked inside the head. Expose exactly one.
            mouth.setPositionZ(name.equals(face.mouth)?-1f:0f);
            float size=name.equals(face.mouth)?1f:.001f;
            mouth.setScale(size,size,size);
            if(face==MaidExpression.PUZZLED && name.equals(face.mouth)) mouth.setScale(.7f,.68f,1f);
        }
        if(face==MaidExpression.PUZZLED && solo && bones.get("Head")!=null){
            var head=bones.get("Head");
            saved.add(new Original(head,head.getRotationX(),head.getRotationY(),head.getRotationZ()));
            head.addRotationZ((float)MaidExpression.questionTilt(t));
        }
        for(int i=0;i<2;i++) {
            boolean right=i==0; String side=right?"Right":"Left";
            var lid=bones.get(side+"Eyelid");
            var brow=bones.get(side+"Eyebrow");
            if(lid!=null && brow!=null){
                var eye=face.eye(t,right,lid.getScaleY(),brow.getPositionY(),brow.getRotationZ());
                save(lid);save(brow);
                saved.add(new Original(brow,brow.getRotationX(),brow.getRotationY(),brow.getRotationZ()));
                lid.setScaleY((float)eye.scale());
                brow.setPositionY((float)eye.browY());
                brow.setRotationZ((float)eye.roll());
                if(face==MaidExpression.JOY) arch(brow,MaidExpression.joyArch(t));
                if(face==MaidExpression.PUZZLED){
                    var gaze=bones.get(side+"EyePublic");
                    if(gaze!=null){
                        save(gaze);
                        gaze.addPositionX((float)(.18*weight*Math.sin(t*Math.PI*2)));
                        gaze.addPositionY(.10f*weight);
                    }
                }
            }
            var ear=bones.get(side+"_ear");
            if(ear!=null){
                saved.add(new Original(ear,ear.getRotationX(),ear.getRotationY(),ear.getRotationZ()));
                ear.addRotationZ(weight*(float)face.earRoll(right,t));
            }
        }
    }
    private static boolean disabled;

    public static MotionOverlay apply(AnimatedGeoModel model,Object entity,float partial) {
        if(disabled || !(entity instanceof EntityMaid m)) return null;
        var playing=MotionSignal.current(m);
        if(playing==null) return null;
        var frame=new MotionOverlay();
        try {
            double progress=(m.tickCount-playing.start()+partial)/playing.ticks();
            var bones=model.bones();
            if(playing.face()!=null)frame.expression(model,playing.face(),progress,playing.action()==null);
            if(playing.action()==null)return frame;
            MaidMotion.Offset offset=(name,x,y,z)->{
                var bone=bones.get(name);
                if(bone==null) return;
                frame.saved.add(new Original(bone,bone.getRotationX(),bone.getRotationY(),bone.getRotationZ()));
                double base=1-playing.action().armBlend(progress,name);
                bone.setRotation((float)(bone.getRotationX()*base+Math.toRadians(x)),
                        (float)(bone.getRotationY()*base+Math.toRadians(y)),
                        (float)(bone.getRotationZ()*base+Math.toRadians(z)));
            };
            var other=playing.partner().get();
            var action=playing.action();
            boolean pat=action==MaidMotion.PAT || action==MaidMotion.STROKE;
            if(other!=null && other.isAlive() && other.level()==m.level() && m.distanceToSqr(other)<9 &&
                    (pat || action==MaidMotion.OFFER || action==MaidMotion.ACCEPT || action==MaidMotion.PRESENT)) {
                var delta=other.getPosition(partial).subtract(m.getPosition(partial));
                double reach=pat?delta.horizontalDistance()-other.getBbWidth()*.38:delta.horizontalDistance()*.5;
                double height=pat?delta.y+other.getBbHeight()-.035:(m.getEyeHeight()+other.getEyeHeight()+delta.y)*.5-.28;
                ContactPose.solve(reach,height,pat).sample(action,progress,offset);
            } else action.sample(progress,offset);
            if(!m.isBegging() && !m.isInWaterOrBubble() && !m.isFallFlying()){
                FullBodyPose.tail(action,progress,offset);
                if(m.onGround() && bones.containsKey("AllBody") && bones.containsKey("DownBody")
                        && bones.containsKey("RightFoot") && bones.containsKey("LeftFoot")){
                    double speed=Math.hypot(m.getX()-m.xo,m.getZ()-m.zo);
                    double standing=1-Math.clamp(Math.max(speed*14,m.walkAnimation.speed(partial)*2.5),0,1);
                    FullBodyPose.stance(action,progress,standing,offset,(name,x,y,z)->{
                        var bone=bones.get(name);if(bone==null)return;
                        frame.save(bone);
                        bone.addPositionX((float)x);bone.addPositionY((float)y);bone.addPositionZ((float)z);
                    });
                }
            }
            return frame;
        } catch(RuntimeException | LinkageError ex) {
            frame.close(); disabled=true;
            MaidAiToolsMod.LOGGER.warn("Body motions disabled for this session",ex);
            return null;
        }
    }
    @Override public void close() {
        if(edges!=null) for(int i=edges.size()-1;i>=0;i--){var edge=edges.get(i);edge.vector.y=edge.y;}
        for(var shape:shapes) {
            shape.bone.setPosition(shape.x,shape.y,shape.z);
            shape.bone.setScale(shape.sx,shape.sy,shape.sz);
        }
        for(int i=saved.size()-1;i>=0;i--) {
            var s=saved.get(i);
            s.bone.setRotationX(s.x);s.bone.setRotationY(s.y);s.bone.setRotationZ(s.z);
        }
    }
}
