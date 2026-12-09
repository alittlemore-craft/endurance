package io.github.alittlemorecraft.endurance.compat;

import io.github.alittlemorecraft.endurance.hook.HookHangingPose;
import io.github.alittlemorecraft.endurance.hook.HookHangingPose.ArmPose;
import javax.annotation.Nullable;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.neoforged.fml.ModList;
import org.slf4j.LoggerFactory;
import traben.entity_model_features.EMFAnimationApi;
import traben.entity_model_features.models.IEMFModel;
import traben.entity_model_features.models.animation.state.EMFBipedPose;
import traben.entity_model_features.models.animation.state.EMFEntityRenderState;
import traben.entity_model_features.models.animation.state.EMFState;
import traben.entity_model_features.models.parts.EMFModelPartRoot;

public final class EmfHookPose {
  private static final ThreadLocal<RenderPose> ACTIVE = new ThreadLocal<>();
  private static final boolean SUPPORTED =
      version("entity_model_features", "3.3.12") && version("entity_texture_features", "7.2.6");

  private EmfHookPose() {}

  public static ModelPart firstPersonPart(PlayerModel<?> model, String name, ModelPart fallback) {
    if (SUPPORTED && model instanceof IEMFModel emf && emf.emf$isEMFModel()) {
      var root = emf.emf$getEMFRootModel();
      // The first-person grip is aligned to the vanilla hand geometry.
      if (root != null && root.vanillaRoot.hasChild(name)) return root.vanillaRoot.getChild(name);
    }
    return fallback;
  }

  public static Runnable thirdPerson(
      AbstractClientPlayer player, PlayerModel<?> model, float partialTick, ArmPose pose) {
    var root =
        SUPPORTED && model instanceof IEMFModel emf && emf.emf$isEMFModel()
            ? emf.emf$getEMFRootModel()
            : null;
    if (root == null) {
      return HookHangingPose.thirdPerson(player, model, partialTick, pose);
    }

    var previous = ACTIVE.get();
    ACTIVE.remove();
    try {
      root.animate();
      var rendered = new RenderPose(player, model, partialTick, pose, root, EMFState.state());
      rendered.apply();
      ACTIVE.set(rendered);
      return () -> {
        try {
          rendered.restore();
        } finally {
          reset(previous);
        }
      };
    } catch (RuntimeException | Error failure) {
      reset(previous);
      throw failure;
    }
  }

  private static void reset(@Nullable RenderPose previous) {
    if (previous == null) ACTIVE.remove();
    else ACTIVE.set(previous);
  }

  private static boolean version(String mod, String expected) {
    return ModList.get()
        .getModContainerById(mod)
        .map(container -> expected.equals(container.getModInfo().getVersion().toString()))
        .orElse(false);
  }

  public static void install() {
    if (!SUPPORTED) return;
    try {
      EMFAnimationApi.registerAnimationHook(new AnimationHook());
    } catch (Exception error) {
      LoggerFactory.getLogger(EmfHookPose.class)
          .warn("Could not register the hook pose with EMF", error);
    }
  }

  private static final class AnimationHook extends EMFAnimationApi.EMFAnimationHook {
    @Override
    public boolean onAnimationStart(AnimationContext context, boolean cancelled) {
      RenderPose rendered = current(context);
      if (rendered != null) rendered.restore();
      return true;
    }

    @Override
    public void onAnimationEnd(AnimationContext context, boolean cancelled) {
      RenderPose rendered = current(context);
      if (rendered != null && context.error() == null) rendered.apply();
    }

    private static @Nullable RenderPose current(AnimationContext context) {
      RenderPose rendered = ACTIVE.get();
      return rendered != null
              && rendered.state != null
              && rendered.state == context.activeState()
              && !rendered.state.isFirstPersonHand()
              && rendered.root == context.animatingModelRoot()
          ? rendered
          : null;
    }
  }

  private static final class RenderPose {
    private final AbstractClientPlayer player;
    private final PlayerModel<?> model;
    private final float partialTick;
    private final ArmPose pose;
    private final EMFModelPartRoot root;
    private final @Nullable EMFEntityRenderState state;
    private @Nullable EMFBipedPose previousBipedPose;
    private @Nullable Runnable restoreArm;

    private RenderPose(
        AbstractClientPlayer player,
        PlayerModel<?> model,
        float partialTick,
        ArmPose pose,
        EMFModelPartRoot root,
        @Nullable EMFEntityRenderState state) {
      this.player = player;
      this.model = model;
      this.partialTick = partialTick;
      this.pose = pose;
      this.root = root;
      this.state = state;
    }

    private void apply() {
      previousBipedPose = state == null ? null : state.getBipedPose();
      restoreArm = HookHangingPose.thirdPerson(player, model, partialTick, pose);
      if (state != null) state.setBipedPose(new EMFBipedPose(model));
    }

    private void restore() {
      if (restoreArm == null) return;
      restoreArm.run();
      restoreArm = null;
      if (state != null) state.setBipedPose(previousBipedPose);
    }
  }
}
