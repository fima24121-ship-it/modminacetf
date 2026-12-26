package dev.robotpig.client;

import dev.robotpig.RobotPigEntity;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3f;

public class RobotPigRenderer extends MobEntityRenderer<RobotPigEntity, RobotPigModel> {
    private static final Identifier TEXTURE = new Identifier("robot_angel_pig", "textures/entity/robot_pig.png");

    public RobotPigRenderer(EntityRendererFactory.Context context) {
        super(context, new RobotPigModel(context.getPart(RobotPigModel.LAYER)), 0.7f);
    }

    @Override
    public Identifier getTexture(RobotPigEntity pig) {
        return TEXTURE;
    }

    @Override
    protected void setupTransforms(RobotPigEntity pig, MatrixStack matrices, float age, float bodyYaw, float tickDelta) {
        super.setupTransforms(pig, matrices, age, bodyYaw, tickDelta);
        tilt(pig, matrices, tickDelta, 0.6);
    }

    /** Rotates around a point pivotY above the entity's feet. */
    public static void tilt(RobotPigEntity pig, MatrixStack matrices, float tickDelta, double pivotY) {
        matrices.translate(0, pivotY, 0);
        matrices.multiply(Vec3f.POSITIVE_X.getDegreesQuaternion(MathHelper.lerpAngleDegrees(tickDelta, pig.prevPose, pig.pose)));
        matrices.multiply(Vec3f.POSITIVE_Z.getDegreesQuaternion(MathHelper.lerpAngleDegrees(tickDelta, pig.prevRoll, pig.roll)));
        matrices.translate(0, -pivotY, 0);
    }
}
