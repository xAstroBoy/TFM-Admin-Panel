package tfmadminpanel.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import tfmadminpanel.ItemBinds;
import tfmadminpanel.ItemBinds.Target;
import tfmadminpanel.ItemBinds.Trigger;
import tfmadminpanel.toolkit.SignWall;

/** Punching, breaking, placing and using, for {@link ItemBinds} and {@link SignWall}.Hitting players and mobs is in MultiPlayerGameModeMixin. */
@Mixin(MultiPlayerGameMode.class)
public abstract class ItemBindBlocksMixin {
    @Unique
    private BlockState tfm$breaking;
    @Unique
    private BlockPos tfm$placingAt;
    @Unique
    private BlockState tfm$placingOver;

    @Inject(method = "startDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void tfm$punch(BlockPos pos, Direction face, CallbackInfoReturnable<Boolean> cir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && ItemBinds.fire(Trigger.HIT_BLOCK, Target.of(pos, mc.level.getBlockState(pos), face))) {
            cir.setReturnValue(true);
        }
    }

    /** Keeps a held button from breaking what the punch bind protects. */
    @Inject(method = "continueDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void tfm$keepPunching(BlockPos pos, Direction face, CallbackInfoReturnable<Boolean> cir) {
        if (ItemBinds.stops(Trigger.HIT_BLOCK)) cir.setReturnValue(false);
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"))
    private void tfm$beforeBreak(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        Minecraft mc = Minecraft.getInstance();
        tfm$breaking = mc.level != null ? mc.level.getBlockState(pos) : null;
    }

    @Inject(method = "destroyBlock", at = @At("RETURN"))
    private void tfm$afterBreak(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        BlockState broken = tfm$breaking;
        tfm$breaking = null;
        if (broken == null || !cir.getReturnValueZ()) return;
        Direction face = Minecraft.getInstance().hitResult instanceof BlockHitResult hit ? hit.getDirection() : null;
        ItemBinds.fire(Trigger.BREAK_BLOCK, Target.of(pos, broken, face));
    }

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void tfm$useOnBlock(LocalPlayer player, InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
        tfm$placingAt = null;
        InteractionResult wall = SignWall.click(player, hand, hit);
        if (wall != null) {
            cir.setReturnValue(wall);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (hand != InteractionHand.MAIN_HAND || mc.level == null) return;
        if (ItemBinds.fire(Trigger.USE_BLOCK, Target.of(hit.getBlockPos(), mc.level.getBlockState(hit.getBlockPos()), hit.getDirection()))) {
            cir.setReturnValue(InteractionResult.SUCCESS);
            return;
        }
        if (ItemBinds.blocksUseOn(mc.level, hit.getBlockPos(), mc.level.getBlockState(hit.getBlockPos()))) {
            // Ends the click without swinging or trying the other hand.
            cir.setReturnValue(InteractionResult.CONSUME);
            return;
        }
        ItemStack held = player.getItemInHand(hand);
        if (held.getItem() instanceof BlockItem) {
            tfm$placingAt = new BlockPlaceContext(player, hand, held, hit).getClickedPos();
            tfm$placingOver = mc.level.getBlockState(tfm$placingAt);
        }
    }

    @Inject(method = "useItemOn", at = @At("RETURN"))
    private void tfm$afterPlace(LocalPlayer player, InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
        BlockPos pos = tfm$placingAt;
        tfm$placingAt = null;
        Minecraft mc = Minecraft.getInstance();
        if (pos == null || mc.level == null || !cir.getReturnValue().consumesAction()) return;
        BlockState now = mc.level.getBlockState(pos);
        // Unchanged means a door or chest was used instead.
        if (now != tfm$placingOver && !now.isAir()) ItemBinds.fire(Trigger.PLACE_BLOCK, Target.of(pos, now, hit.getDirection()));
    }

    @Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
    private void tfm$useInAir(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        HitResult hit = Minecraft.getInstance().hitResult;
        // Also called after a block or mob ignored the click; those have their own triggers.
        if (hand != InteractionHand.MAIN_HAND) return;
        boolean air = hit == null || hit.getType() == HitResult.Type.MISS;
        if (air && ItemBinds.fire(Trigger.USE_AIR, Target.NONE)) cir.setReturnValue(InteractionResult.SUCCESS);
        else if (ItemBinds.blocksUse(Trigger.USE_AIR)) cir.setReturnValue(InteractionResult.CONSUME);
    }
}
