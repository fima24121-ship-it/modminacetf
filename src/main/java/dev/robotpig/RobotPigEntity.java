package dev.robotpig;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.passive.PigEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

public class RobotPigEntity extends PigEntity {
    private static final TrackedData<Float> PITCH = DataTracker.registerData(RobotPigEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Float> ROLL = DataTracker.registerData(RobotPigEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Float> THRUST = DataTracker.registerData(RobotPigEntity.class, TrackedDataHandlerRegistry.FLOAT);

    // Flight tuning (blocks per tick).
    private static final double CRUISE = 0.75, REVERSE = 0.3, VERTICAL = 0.4, SMOOTH = 0.09;
    private static final float TURN = 3.5f;
    private static final int HALF_LOOP_TICKS = 26, FULL_LOOP_TICKS = 44;

    // Input, set by the rider's client.
    private boolean forward, back, left, right, up, down, flipPressed;

    // Flight state on the rider's client.
    private boolean inverted, loopArmed = true;
    private int loopTick, loopLength;
    private float loopFrom, loopTo, loopYaw, lastRiderYaw;

    // Visual pose (all sides), with previous values for smooth interpolation.
    public float pose, prevPose, roll, prevRoll, thrust, prevThrust, wings, prevWings;
    // First-person camera offsets for loops (rider's client only).
    public float camPitch, prevCamPitch, camRoll, prevCamRoll;

    public RobotPigEntity(EntityType<? extends PigEntity> type, World world) {
        super(type, world);
    }

    @Override
    protected void initDataTracker() {
        super.initDataTracker();
        dataTracker.startTracking(PITCH, 0f);
        dataTracker.startTracking(ROLL, 0f);
        dataTracker.startTracking(THRUST, 0f);
    }

    public void setSyncedPose(float p, float r, float t) {
        dataTracker.set(PITCH, p);
        dataTracker.set(ROLL, r);
        dataTracker.set(THRUST, t);
    }

    public void setInput(boolean f, boolean b, boolean l, boolean r, boolean u, boolean d, boolean flip) {
        forward = f; back = b; left = l; right = r; up = u; down = d;
        flipPressed |= flip;
    }

    /** True when there is no block within 0.6 below the pig. */
    public boolean isHighAboveGround() {
        return world.isSpaceEmpty(this, getBoundingBox().offset(0, -0.6, 0));
    }

    @Override
    public ActionResult interactMob(PlayerEntity player, Hand hand) {
        if (!hasPassengers() && !player.shouldCancelInteraction()) {
            if (!world.isClient) player.startRiding(this);
            return ActionResult.success(world.isClient);
        }
        return ActionResult.PASS;
    }

    @Override public boolean isBreedingItem(ItemStack stack) { return false; }
    @Override public PigEntity createChild(ServerWorld world, PassiveEntity other) { return null; }
    @Override public boolean handleFallDamage(float distance, float multiplier, DamageSource source) { return false; }

    @Override
    public void travel(Vec3d movementInput) {
        Entity passenger = getPrimaryPassenger();
        if (isAlive() && passenger instanceof PlayerEntity rider) {
            fallDistance = 0;
            rider.fallDistance = 0;
            if (isLogicalSideForUpdatingMovement()) fly(rider);
            else setVelocity(Vec3d.ZERO);
            return;
        }
        Vec3d v = getVelocity();
        if (v.y < -0.3) setVelocity(v.x, -0.3, v.z); // soft landing
        super.travel(movementInput);
    }

    private void fly(PlayerEntity rider) {
        boolean powered = canBeControlledByRider(); // carrot on a stick in either hand
        boolean airborne = isHighAboveGround();
        boolean flip = flipPressed;
        flipPressed = false;
        stepHeight = 1.0f;

        if (loopLength > 0) {
            if (powered) { tickLoop(rider); return; }
            loopLength = 0;
            camPitch = prevCamPitch = 0;
        }

        float pitch = rider.getPitch();
        if (pitch > -45) loopArmed = true;
        boolean lookedUp = forward && loopArmed && pitch <= -80;

        if (inverted && (!powered || !airborne || back || flip || lookedUp)) {
            unroll(rider);
            if (lookedUp) loopArmed = false;
        } else if (powered && airborne && !inverted && lookedUp) {
            loopArmed = false;
            startLoop(rider, 180, HALF_LOOP_TICKS);
            return;
        } else if (powered && airborne && !inverted && flip) {
            startLoop(rider, 360, FULL_LOOP_TICKS);
            return;
        }

        if (powered) {
            if (left) rider.setYaw(rider.getYaw() - TURN);
            if (right) rider.setYaw(rider.getYaw() + TURN);
        }
        float yaw = rider.getYaw();
        float turn = MathHelper.clamp(MathHelper.wrapDegrees(yaw - lastRiderYaw), -12, 12);
        lastRiderYaw = yaw;
        face(inverted ? yaw + 180 : yaw);

        Vec3d target = Vec3d.ZERO;
        if (powered) {
            if (forward) target = target.add(Vec3d.fromPolar(rider.getPitch(), yaw).multiply(CRUISE));
            if (back) target = target.add(Vec3d.fromPolar(0, yaw).multiply(-REVERSE));
            if (up) target = target.add(0, VERTICAL, 0);
            if (down) target = target.add(0, -VERTICAL, 0);
        } else if (airborne) {
            target = new Vec3d(0, -0.18, 0); // lost the rod: glide down
        }

        Vec3d velocity = getVelocity().add(target.subtract(getVelocity()).multiply(SMOOTH));
        // Press lightly into the ground when idle so that the pig really lands.
        if (!airborne && target.y == 0) velocity = new Vec3d(velocity.x, -0.08, velocity.z);
        setVelocity(velocity);
        move(MovementType.SELF, velocity);

        float climb = airborne && powered && forward ? -rider.getPitch() : 0;
        float poseTarget = inverted ? 180 - climb : climb;
        pose = MathHelper.lerpAngleDegrees(0.2f, pose, poseTarget);
        roll = MathHelper.lerpAngleDegrees(0.15f, roll, airborne ? -turn * 4 : 0);
        thrust += ((powered && airborne && forward ? 1f : 0f) - thrust) * 0.12f;
        camPitch *= 0.7f;
        camRoll = MathHelper.lerpAngleDegrees(0.2f, camRoll, 0);
    }

    private void startLoop(PlayerEntity rider, float to, int ticks) {
        loopYaw = rider.getYaw();
        loopFrom = -rider.getPitch();
        loopTo = to;
        loopLength = ticks;
        loopTick = 0;
        // Move the view angle from the player into the camera offset: no visible jump.
        pose = prevPose = loopFrom;
        camPitch = prevCamPitch = -loopFrom;
        rider.setPitch(0);
        rider.prevPitch = 0;
        tickLoop(rider);
    }

    private void tickLoop(PlayerEntity rider) {
        loopTick++;
        float t = (float) loopTick / loopLength;
        float eased = t * t * (3 - 2 * t);
        pose = MathHelper.lerp(eased, loopFrom, loopTo);
        camPitch = -pose;
        roll *= 0.8f;
        thrust += (1 - thrust) * 0.2f;
        rider.setYaw(loopYaw);
        rider.setPitch(0);
        face(loopYaw);

        double rad = Math.toRadians(pose);
        Vec3d velocity = Vec3d.fromPolar(0, loopYaw).multiply(Math.cos(rad) * CRUISE)
            .add(0, Math.sin(rad) * CRUISE, 0);
        setVelocity(velocity);
        move(MovementType.SELF, velocity);

        if (loopTick >= loopLength) {
            loopLength = 0;
            camPitch = prevCamPitch = 0;
            if (loopTo == 180) {
                // Now flying back, upside down. Turn the view to the new direction.
                inverted = true;
                rider.setYaw(loopYaw + 180);
                rider.prevYaw = loopYaw + 180;
                camRoll = prevCamRoll = 180;
                pose = prevPose = 180;
            } else {
                pose = prevPose = 0;
            }
            lastRiderYaw = rider.getYaw();
        }
    }

    /** Leaves inverted flight with a half roll. */
    private void unroll(PlayerEntity rider) {
        inverted = false;
        pose = prevPose = 180 - pose;
        roll = prevRoll = 180;
        face(rider.getYaw());
        prevYaw = bodyYaw = prevBodyYaw = rider.getYaw();
    }

    private void face(float yaw) {
        setYaw(yaw);
        bodyYaw = yaw;
        headYaw = yaw;
    }

    @Override
    public void tick() {
        prevPose = pose;
        prevRoll = roll;
        prevThrust = thrust;
        prevWings = wings;
        prevCamPitch = camPitch;
        prevCamRoll = camRoll;
        super.tick();

        Entity passenger = getPrimaryPassenger();
        boolean localRider = passenger instanceof PlayerEntity && isLogicalSideForUpdatingMovement();
        if (localRider) {
            // Vanilla body control may turn the body towards the velocity; undo that.
            bodyYaw = getYaw();
            headYaw = getYaw();
        } else {
            if (!hasPassengers()) {
                inverted = false;
                loopLength = 0;
                camPitch = camRoll = 0;
                if (!world.isClient) setSyncedPose(0, 0, 0);
            } else {
                bodyYaw = getYaw();
            }
            pose = MathHelper.lerpAngleDegrees(0.5f, pose, dataTracker.get(PITCH));
            roll = MathHelper.lerpAngleDegrees(0.5f, roll, dataTracker.get(ROLL));
            thrust += (dataTracker.get(THRUST) - thrust) * 0.5f;
        }
        wings += ((isHighAboveGround() ? 1f : 0f) - wings) * 0.12f;

        if (world.isClient && thrust > 0.5f) {
            Vec3d tail = getPos().subtract(Vec3d.fromPolar(0, getYaw()).multiply(inverted ? -0.8 : 0.8));
            world.addParticle(ParticleTypes.CLOUD, tail.x, tail.y + 0.6, tail.z, 0, 0, 0);
        }
    }
}
