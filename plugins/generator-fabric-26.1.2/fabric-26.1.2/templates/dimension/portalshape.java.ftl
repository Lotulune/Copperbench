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

<#-- Explicit port of the Minecraft 26.1.2 PortalShape: Fabric decompiles vanilla with CFR, so patching its source text is not reliable -->
public class ${name}PortalShape {

	private static final int MIN_WIDTH = 2;
	public static final int MAX_WIDTH = 21;
	private static final int MIN_HEIGHT = 3;
	public static final int MAX_HEIGHT = 21;
	private static final float SAFE_TRAVEL_MAX_ENTITY_XY = 4.0F;

	private static final BlockBehaviour.StatePredicate FRAME = (state, level, pos) -> state.is(${mappedBlockToBlock(data.portalFrame)});

	private final Direction.Axis axis;
	private final Direction rightDir;
	private final int numPortalBlocks;
	private final BlockPos bottomLeft;
	private final int height;
	private final int width;

	private ${name}PortalShape(Direction.Axis axis, int portalBlockCount, Direction rightDir, BlockPos bottomLeft, int width, int height) {
		this.axis = axis;
		this.numPortalBlocks = portalBlockCount;
		this.rightDir = rightDir;
		this.bottomLeft = bottomLeft;
		this.width = width;
		this.height = height;
	}

	public static Optional<${name}PortalShape> findEmptyPortalShape(LevelAccessor level, BlockPos pos, Direction.Axis preferredAxis) {
		return findPortalShape(level, pos, shape -> shape.isValid() && shape.numPortalBlocks == 0, preferredAxis);
	}

	public static Optional<${name}PortalShape> findPortalShape(LevelAccessor level, BlockPos pos, java.util.function.Predicate<${name}PortalShape> isValid,
			Direction.Axis preferredAxis) {
		Optional<${name}PortalShape> firstAxis = Optional.of(findAnyShape(level, pos, preferredAxis)).filter(isValid);
		if (firstAxis.isPresent())
			return firstAxis;
		Direction.Axis otherAxis = preferredAxis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
		return Optional.of(findAnyShape(level, pos, otherAxis)).filter(isValid);
	}

	public static ${name}PortalShape findAnyShape(BlockGetter level, BlockPos pos, Direction.Axis axis) {
		Direction rightDir = axis == Direction.Axis.X ? Direction.WEST : Direction.SOUTH;
		BlockPos bottomLeft = calculateBottomLeft(level, rightDir, pos);
		if (bottomLeft == null)
			return new ${name}PortalShape(axis, 0, rightDir, pos, 0, 0);
		int width = calculateWidth(level, bottomLeft, rightDir);
		if (width == 0)
			return new ${name}PortalShape(axis, 0, rightDir, bottomLeft, 0, 0);
		MutableInt portalBlockCount = new MutableInt();
		int height = calculateHeight(level, bottomLeft, rightDir, width, portalBlockCount);
		return new ${name}PortalShape(axis, portalBlockCount.intValue(), rightDir, bottomLeft, width, height);
	}

	@Nullable private static BlockPos calculateBottomLeft(BlockGetter level, Direction rightDir, BlockPos pos) {
		int minY = Math.max(level.getMinY(), pos.getY() - MAX_HEIGHT);
		while (pos.getY() > minY && isEmpty(level.getBlockState(pos.below())))
			pos = pos.below();
		Direction leftDir = rightDir.getOpposite();
		int edge = getDistanceUntilEdgeAboveFrame(level, pos, leftDir) - 1;
		if (edge < 0)
			return null;
		return pos.relative(leftDir, edge);
	}

	private static int calculateWidth(BlockGetter level, BlockPos bottomLeft, Direction rightDir) {
		int width = getDistanceUntilEdgeAboveFrame(level, bottomLeft, rightDir);
		if (width < MIN_WIDTH || width > MAX_WIDTH)
			return 0;
		return width;
	}

	private static int getDistanceUntilEdgeAboveFrame(BlockGetter level, BlockPos pos, Direction direction) {
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		for (int width = 0; width <= MAX_WIDTH; ++width) {
			cursor.set(pos).move(direction, width);
			BlockState state = level.getBlockState(cursor);
			if (!isEmpty(state)) {
				if (FRAME.test(state, level, cursor))
					return width;
				break;
			}
			BlockState belowState = level.getBlockState(cursor.move(Direction.DOWN));
			if (!FRAME.test(belowState, level, cursor))
				break;
		}
		return 0;
	}

	private static int calculateHeight(BlockGetter level, BlockPos bottomLeft, Direction rightDir, int width, MutableInt portalBlockCount) {
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		int height = getDistanceUntilTop(level, bottomLeft, rightDir, cursor, width, portalBlockCount);
		if (height < MIN_HEIGHT || height > MAX_HEIGHT || !hasTopFrame(level, bottomLeft, rightDir, cursor, width, height))
			return 0;
		return height;
	}

	private static boolean hasTopFrame(BlockGetter level, BlockPos bottomLeft, Direction rightDir, BlockPos.MutableBlockPos cursor, int width, int height) {
		for (int i = 0; i < width; ++i) {
			BlockPos.MutableBlockPos framePos = cursor.set(bottomLeft).move(Direction.UP, height).move(rightDir, i);
			if (!FRAME.test(level.getBlockState(framePos), level, framePos))
				return false;
		}
		return true;
	}

	private static int getDistanceUntilTop(BlockGetter level, BlockPos bottomLeft, Direction rightDir, BlockPos.MutableBlockPos cursor, int width,
			MutableInt portalBlockCount) {
		for (int height = 0; height < MAX_HEIGHT; ++height) {
			cursor.set(bottomLeft).move(Direction.UP, height).move(rightDir, -1);
			if (!FRAME.test(level.getBlockState(cursor), level, cursor))
				return height;
			cursor.set(bottomLeft).move(Direction.UP, height).move(rightDir, width);
			if (!FRAME.test(level.getBlockState(cursor), level, cursor))
				return height;
			for (int i = 0; i < width; ++i) {
				cursor.set(bottomLeft).move(Direction.UP, height).move(rightDir, i);
				BlockState state = level.getBlockState(cursor);
				if (!isEmpty(state))
					return height;
				if (state.is(${JavaModName}Blocks.${REGISTRYNAME}_PORTAL))
					portalBlockCount.increment();
			}
		}
		return MAX_HEIGHT;
	}

	private static boolean isEmpty(BlockState state) {
		return state.isAir() || state.is(${JavaModName}Blocks.${REGISTRYNAME}_PORTAL);
	}

	public boolean isValid() {
		return this.width >= MIN_WIDTH && this.width <= MAX_WIDTH && this.height >= MIN_HEIGHT && this.height <= MAX_HEIGHT;
	}

	public void createPortalBlocks(LevelAccessor level) {
		BlockState portalState = ${JavaModName}Blocks.${REGISTRYNAME}_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, this.axis);
		BlockPos.betweenClosed(this.bottomLeft, this.bottomLeft.relative(Direction.UP, this.height - 1).relative(this.rightDir, this.width - 1))
				.forEach(pos -> level.setBlock(pos, portalState, 18));
	}

	public boolean isComplete() {
		return this.isValid() && this.numPortalBlocks == this.width * this.height;
	}

	public static Vec3 getRelativePosition(BlockUtil.FoundRectangle rectangle, Direction.Axis axis, Vec3 position, EntityDimensions dimensions) {
		double width = rectangle.axis1Size - (double) dimensions.width();
		double height = rectangle.axis2Size - (double) dimensions.height();
		BlockPos bottomMin = rectangle.minCorner;
		double relativeRight;
		if (width > 0) {
			double bottomStart = bottomMin.get(axis) + dimensions.width() / 2.0;
			relativeRight = Mth.clamp(Mth.inverseLerp(position.get(axis) - bottomStart, 0, width), 0, 1);
		} else {
			relativeRight = 0.5;
		}
		double relativeUp;
		if (height > 0) {
			relativeUp = Mth.clamp(Mth.inverseLerp(position.get(Direction.Axis.Y) - bottomMin.get(Direction.Axis.Y), 0, height), 0, 1);
		} else {
			relativeUp = 0;
		}
		Direction.Axis forwardAxis = axis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
		double relativeForward = position.get(forwardAxis) - (bottomMin.get(forwardAxis) + 0.5);
		return new Vec3(relativeRight, relativeUp, relativeForward);
	}

	public static Vec3 findCollisionFreePosition(Vec3 bottomCenter, ServerLevel serverLevel, Entity entity, EntityDimensions dimensions) {
		if (dimensions.width() > SAFE_TRAVEL_MAX_ENTITY_XY || dimensions.height() > SAFE_TRAVEL_MAX_ENTITY_XY)
			return bottomCenter;
		double halfHeight = dimensions.height() / 2.0;
		Vec3 center = bottomCenter.add(0, halfHeight, 0);
		VoxelShape allowedCenters = Shapes.create(AABB.ofSize(center, dimensions.width(), 0, dimensions.width()).expandTowards(0, 1, 0).inflate(1.0E-6));
		Optional<Vec3> collisionFreePosition = serverLevel.findFreePosition(entity, allowedCenters, center, dimensions.width(), dimensions.height(), dimensions.width());
		return collisionFreePosition.map(position -> position.subtract(0, halfHeight, 0)).orElse(bottomCenter);
	}

}
<#-- @formatter:on -->
