package io.github.alittlemorecraft.endurance.rope;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

final class PitonBlock extends BaseEntityBlock {
  static final DirectionProperty FACE = BlockStateProperties.FACING;
  static final double DEPTH = 3.25 / 16;
  private static final MapCodec<PitonBlock> CODEC = simpleCodec(PitonBlock::new);

  PitonBlock(Properties properties) {
    super(properties);
  }

  @Override
  protected MapCodec<PitonBlock> codec() {
    return CODEC;
  }

  @Override
  protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
    builder.add(FACE);
  }

  @Override
  public Item asItem() {
    return RopeItems.ANCHOR.get();
  }

  @Override
  public Eye newBlockEntity(BlockPos pos, BlockState state) {
    return new Eye(pos, state);
  }

  @Override
  protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
    Direction face = state.getValue(FACE);
    BlockPos base = pos.relative(face.getOpposite());
    return level.getBlockState(base).isFaceSturdy(level, base, face);
  }

  @Override
  protected BlockState updateShape(
      BlockState state,
      Direction direction,
      BlockState neighbour,
      LevelAccessor level,
      BlockPos pos,
      BlockPos from) {
    return direction == state.getValue(FACE).getOpposite() && !state.canSurvive(level, pos)
        ? Blocks.AIR.defaultBlockState()
        : state;
  }

  @Override
  protected VoxelShape getShape(
      BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
    Direction face = state.getValue(FACE);
    Vec3 center = level.getBlockEntity(pos) instanceof Eye eye ? eye.offset : middle(face);
    Vec3 normal = Vec3.atLowerCornerOf(face.getNormal());
    Vec3 back = center.subtract(normal.scale(DEPTH));
    var eye = new AABB(center, center).inflate(.145);
    var stem = new AABB(back.add(normal.scale(.055)), center).inflate(.055);
    return Shapes.or(Shapes.create(eye), Shapes.create(stem));
  }

  static boolean place(ServerLevel level, RopeLine.Support support) {
    var pos = support.cell();
    if (!level.isEmptyBlock(pos) || !level.getWorldBorder().isWithinBounds(pos)) return false;
    var state = RopeItems.PITON.get().defaultBlockState().setValue(FACE, support.face());
    if (!state.canSurvive(level, pos) || !level.setBlockAndUpdate(pos, state)) return false;
    if (!(level.getBlockEntity(pos) instanceof Eye eye)) {
      level.removeBlock(pos, false);
      return false;
    }
    eye.offset = support.pin().subtract(Vec3.atLowerCornerOf(pos));
    eye.setChanged();
    level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
    return true;
  }

  private static Vec3 middle(Direction face) {
    return new Vec3(.5, .5, .5).add(Vec3.atLowerCornerOf(face.getNormal()).scale(DEPTH - .5));
  }

  static final class Eye extends BlockEntity {
    private Vec3 offset;

    Eye(BlockPos pos, BlockState state) {
      super(RopeItems.EYE.get(), pos, state);
      offset = middle(state.getValue(FACE));
    }

    Vec3 offset() {
      return offset;
    }

    RopeLine.Support support() {
      Direction face = getBlockState().getValue(FACE);
      return new RopeLine.Support(
          worldPosition.relative(face.getOpposite()),
          face,
          RopeLine.Kind.ANCHOR,
          Vec3.atLowerCornerOf(worldPosition).add(offset));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
      super.saveAdditional(tag, registries);
      tag.putDouble("eyeX", offset.x);
      tag.putDouble("eyeY", offset.y);
      tag.putDouble("eyeZ", offset.z);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
      super.loadAdditional(tag, registries);
      if (tag.contains("eyeX"))
        offset = new Vec3(tag.getDouble("eyeX"), tag.getDouble("eyeY"), tag.getDouble("eyeZ"));
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
      return saveWithoutMetadata(registries);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
      return ClientboundBlockEntityDataPacket.create(this);
    }
  }
}
