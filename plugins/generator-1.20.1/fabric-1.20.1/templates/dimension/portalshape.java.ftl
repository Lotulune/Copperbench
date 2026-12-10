<#--
 # This file is part of Fabric-Generator-MCreator.
 # Copyright (C) 2012-2020, Pylo
 # Copyright (C) 2020-2026, Pylo, opensource contributors
 # Copyright (C) 2020-2026, Goldorion, opensource contributors
 #
 # Fabric-Generator-MCreator is free software: you can redistribute it and/or modify
 # it under the terms of the GNU General Public License as published by
 # the Free Software Foundation, either version 3 of the License, or
 # (at your option) any later version.
 #
 # Fabric-Generator-MCreator is distributed in the hope that it will be useful,
 # but WITHOUT ANY WARRANTY; without even the implied warranty of
 # MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 # GNU General Public License for more details.
 #
 # You should have received a copy of the GNU General Public License
 # along with Fabric-Generator-MCreator. If not, see <https://www.gnu.org/licenses/>.
-->

<#-- @formatter:off -->
<#include "../mcitems.ftl">

package ${package}.world.teleporter;

<#-- Explicit port of the Minecraft 1.20.1 PortalShape: Fabric decompiles vanilla with CFR, so patching its source text is not reliable -->
public class ${name}PortalShape {

	private static final int MIN_WIDTH = 2;
	public static final int MAX_WIDTH = 21;
	private static final int MIN_HEIGHT = 3;
	public static final int MAX_HEIGHT = 21;

	private static final BlockBehaviour.StatePredicate FRAME = (state, world, pos) -> state.is(${mappedBlockToBlock(data.portalFrame)});

	private final LevelAccessor level;
	private final Direction.Axis axis;
	private final Direction rightDir;
	private int numPortalBlocks;
	@Nullable private BlockPos bottomLeft;
	private int height;
	private final int width;

	public static Optional<${name}PortalShape> findEmptyPortalShape(LevelAccessor world, BlockPos pos, Direction.Axis axis) {
		return findPortalShape(world, pos, shape -> shape.isValid() && shape.numPortalBlocks == 0, axis);
	}

	public static Optional<${name}PortalShape> findPortalShape(LevelAccessor world, BlockPos pos, java.util.function.Predicate<${name}PortalShape> predicate, Direction.Axis axis) {
		Optional<${name}PortalShape> optional = Optional.of(new ${name}PortalShape(world, pos, axis)).filter(predicate);
		if (optional.isPresent())
			return optional;
		Direction.Axis otherAxis = axis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
		return Optional.of(new ${name}PortalShape(world, pos, otherAxis)).filter(predicate);
	}

	public ${name}PortalShape(LevelAccessor world, BlockPos pos, Direction.Axis axis) {
		this.level = world;
		this.axis = axis;
		this.rightDir = axis == Direction.Axis.X ? Direction.WEST : Direction.SOUTH;
		this.bottomLeft = this.calculateBottomLeft(pos);
		if (this.bottomLeft == null) {
			this.bottomLeft = pos;
			this.width = 1;
			this.height = 1;
		} else {
			this.width = this.calculateWidth();
			if (this.width > 0)
				this.height = this.calculateHeight();
		}
	}

	@Nullable private BlockPos calculateBottomLeft(BlockPos pos) {
		int minY = Math.max(this.level.getMinBuildHeight(), pos.getY() - MAX_HEIGHT);
		while (pos.getY() > minY && isEmpty(this.level.getBlockState(pos.below())))
			pos = pos.below();
		Direction leftDir = this.rightDir.getOpposite();
		int distance = this.getDistanceUntilEdgeAboveFrame(pos, leftDir) - 1;
		return distance < 0 ? null : pos.relative(leftDir, distance);
	}

	private int calculateWidth() {
		int distance = this.getDistanceUntilEdgeAboveFrame(this.bottomLeft, this.rightDir);
		return distance >= MIN_WIDTH && distance <= MAX_WIDTH ? distance : 0;
	}

	private int getDistanceUntilEdgeAboveFrame(BlockPos pos, Direction direction) {
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		for (int i = 0; i <= MAX_WIDTH; ++i) {
			cursor.set(pos).move(direction, i);
			BlockState state = this.level.getBlockState(cursor);
			if (!isEmpty(state)) {
				if (FRAME.test(state, this.level, cursor))
					return i;
				break;
			}
			BlockState below = this.level.getBlockState(cursor.move(Direction.DOWN));
			if (!FRAME.test(below, this.level, cursor))
				break;
		}
		return 0;
	}

	private int calculateHeight() {
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		int distance = this.getDistanceUntilTop(cursor);
		return distance >= MIN_HEIGHT && distance <= MAX_HEIGHT && this.hasTopFrame(cursor, distance) ? distance : 0;
	}

	private boolean hasTopFrame(BlockPos.MutableBlockPos cursor, int distance) {
		for (int i = 0; i < this.width; ++i) {
			BlockPos.MutableBlockPos framePos = cursor.set(this.bottomLeft).move(Direction.UP, distance).move(this.rightDir, i);
			if (!FRAME.test(this.level.getBlockState(framePos), this.level, framePos))
				return false;
		}
		return true;
	}

	private int getDistanceUntilTop(BlockPos.MutableBlockPos cursor) {
		for (int i = 0; i < MAX_HEIGHT; ++i) {
			cursor.set(this.bottomLeft).move(Direction.UP, i).move(this.rightDir, -1);
			if (!FRAME.test(this.level.getBlockState(cursor), this.level, cursor))
				return i;
			cursor.set(this.bottomLeft).move(Direction.UP, i).move(this.rightDir, this.width);
			if (!FRAME.test(this.level.getBlockState(cursor), this.level, cursor))
				return i;
			for (int j = 0; j < this.width; ++j) {
				cursor.set(this.bottomLeft).move(Direction.UP, i).move(this.rightDir, j);
				BlockState state = this.level.getBlockState(cursor);
				if (!isEmpty(state))
					return i;
				if (state.is(${JavaModName}Blocks.${REGISTRYNAME}_PORTAL))
					++this.numPortalBlocks;
			}
		}
		return MAX_HEIGHT;
	}

	private static boolean isEmpty(BlockState state) {
		return state.isAir() || state.is(BlockTags.FIRE) || state.is(${JavaModName}Blocks.${REGISTRYNAME}_PORTAL);
	}

	public boolean isValid() {
		return this.bottomLeft != null && this.width >= MIN_WIDTH && this.width <= MAX_WIDTH && this.height >= MIN_HEIGHT && this.height <= MAX_HEIGHT;
	}

	public void createPortalBlocks() {
		BlockState portalState = ${JavaModName}Blocks.${REGISTRYNAME}_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, this.axis);
		BlockPos.betweenClosed(this.bottomLeft, this.bottomLeft.relative(Direction.UP, this.height - 1).relative(this.rightDir, this.width - 1))
				.forEach(pos -> this.level.setBlock(pos, portalState, 18));
	}

	public boolean isComplete() {
		return this.isValid() && this.numPortalBlocks == this.width * this.height;
	}

	<#-- Vanilla 1.20.1 keeps this helper private -->
	public static Vec3 findCollisionFreePosition(Vec3 bottomCenter, ServerLevel serverLevel, Entity entity, EntityDimensions dimensions) {
		if (dimensions.width > 4.0F || dimensions.height > 4.0F)
			return bottomCenter;
		double halfHeight = dimensions.height / 2.0;
		Vec3 center = bottomCenter.add(0, halfHeight, 0);
		VoxelShape allowedCenters = Shapes.create(AABB.ofSize(center, dimensions.width, 0, dimensions.width).expandTowards(0, 1, 0).inflate(1.0E-6));
		Optional<Vec3> collisionFreePosition = serverLevel.findFreePosition(entity, allowedCenters, center, dimensions.width, dimensions.height, dimensions.width);
		return collisionFreePosition.map(position -> position.subtract(0, halfHeight, 0)).orElse(bottomCenter);
	}

}
<#-- @formatter:on -->
