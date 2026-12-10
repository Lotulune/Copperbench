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

<#-- Explicit port of the Minecraft 1.20.1 PortalForcer: Fabric decompiles vanilla with CFR, so patching its source text is not reliable -->
public class ${name}Teleporter {

	public static Holder<PoiType> poi = null;

	public static void registerPointOfInterest() {
		PoiType poiType = net.fabricmc.fabric.api.object.builder.v1.world.poi.PointOfInterestHelper.register(new ResourceLocation("${modid}:${registryname}_portal"), 0, 1, ImmutableSet.copyOf(${JavaModName}Blocks.${REGISTRYNAME}_PORTAL.getStateDefinition().getPossibleStates()));
		poi = BuiltInRegistries.POINT_OF_INTEREST_TYPE.wrapAsHolder(poiType);
	}

	private final ServerLevel level;

	public ${name}Teleporter(ServerLevel level) {
		this.level = level;
	}

	public Optional<BlockUtil.FoundRectangle> findPortalAround(BlockPos pos, boolean insideDimension, WorldBorder worldBorder) {
		PoiManager poiManager = this.level.getPoiManager();
		int searchRadius = insideDimension ? 16 : 128;
		poiManager.ensureLoadedAndValid(this.level, pos, searchRadius);
		ResourceKey<PoiType> poiKey = poi.unwrapKey().get();
		Optional<PoiRecord> closest = poiManager.getInSquare(type -> type.is(poiKey), pos, searchRadius, PoiManager.Occupancy.ANY)
				.filter(record -> worldBorder.isWithinBounds(record.getPos()))
				.sorted(Comparator.<PoiRecord>comparingDouble(record -> record.getPos().distSqr(pos)).thenComparingInt(record -> record.getPos().getY()))
				.filter(record -> this.level.getBlockState(record.getPos()).hasProperty(BlockStateProperties.HORIZONTAL_AXIS))
				.findFirst();
		return closest.map(record -> {
			BlockPos portalPos = record.getPos();
			this.level.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(portalPos), 3, portalPos);
			BlockState portalState = this.level.getBlockState(portalPos);
			return BlockUtil.getLargestRectangleAround(portalPos, portalState.getValue(BlockStateProperties.HORIZONTAL_AXIS), 21, Direction.Axis.Y, 21,
					candidate -> this.level.getBlockState(candidate) == portalState);
		});
	}

	public Optional<BlockUtil.FoundRectangle> createPortal(BlockPos pos, Direction.Axis axis) {
		Direction direction = Direction.get(Direction.AxisDirection.POSITIVE, axis);
		double bestDistance = -1;
		BlockPos bestPos = null;
		double fallbackDistance = -1;
		BlockPos fallbackPos = null;
		WorldBorder worldBorder = this.level.getWorldBorder();
		int maxY = Math.min(this.level.getMaxBuildHeight(), this.level.getMinBuildHeight() + this.level.getLogicalHeight()) - 1;
		BlockPos.MutableBlockPos cursor = pos.mutable();

		for (BlockPos.MutableBlockPos column : BlockPos.spiralAround(pos, 16, Direction.EAST, Direction.SOUTH)) {
			int top = Math.min(maxY, this.level.getHeight(Heightmap.Types.MOTION_BLOCKING, column.getX(), column.getZ()));
			if (!worldBorder.isWithinBounds(column) || !worldBorder.isWithinBounds(column.move(direction, 1)))
				continue;
			column.move(direction.getOpposite(), 1);
			for (int y = top; y >= this.level.getMinBuildHeight(); --y) {
				column.setY(y);
				if (!this.canPortalReplaceBlock(column))
					continue;
				int airTop = y;
				while (y > this.level.getMinBuildHeight() && this.canPortalReplaceBlock(column.move(Direction.DOWN)))
					--y;
				int airHeight = airTop - y;
				if (y + 4 > maxY || (airHeight > 0 && airHeight < 3))
					continue;
				column.setY(y);
				if (!this.canHostFrame(column, cursor, direction, 0))
					continue;
				double distance = pos.distSqr(column);
				if (this.canHostFrame(column, cursor, direction, -1) && this.canHostFrame(column, cursor, direction, 1)
						&& (bestDistance == -1 || bestDistance > distance)) {
					bestDistance = distance;
					bestPos = column.immutable();
				}
				if (bestDistance == -1 && (fallbackDistance == -1 || fallbackDistance > distance)) {
					fallbackDistance = distance;
					fallbackPos = column.immutable();
				}
			}
		}

		if (bestDistance == -1 && fallbackDistance != -1) {
			bestPos = fallbackPos;
			bestDistance = fallbackDistance;
		}

		if (bestDistance == -1) {
			int highestY = maxY - 9;
			int lowestY = Math.max(this.level.getMinBuildHeight() + 1, 70);
			if (highestY < lowestY)
				return Optional.empty();
			bestPos = new BlockPos(pos.getX() - direction.getStepX(), Mth.clamp(pos.getY(), lowestY, highestY), pos.getZ() - direction.getStepZ()).immutable();
			bestPos = worldBorder.clampToBounds(bestPos.getX(), bestPos.getY(), bestPos.getZ());
			Direction sideways = direction.getClockWise();
			for (int side = -1; side < 2; ++side) {
				for (int depth = 0; depth < 2; ++depth) {
					for (int height = -1; height < 3; ++height) {
						BlockState platformState = height < 0 ? ${mappedBlockToBlock(data.portalFrame)}.defaultBlockState() : Blocks.AIR.defaultBlockState();
						cursor.setWithOffset(bestPos, depth * direction.getStepX() + side * sideways.getStepX(), height,
								depth * direction.getStepZ() + side * sideways.getStepZ());
						this.level.setBlockAndUpdate(cursor, platformState);
					}
				}
			}
		}

		for (int width = -1; width < 3; ++width) {
			for (int height = -1; height < 4; ++height) {
				if (width == -1 || width == 2 || height == -1 || height == 3) {
					cursor.setWithOffset(bestPos, width * direction.getStepX(), height, width * direction.getStepZ());
					this.level.setBlock(cursor, ${mappedBlockToBlock(data.portalFrame)}.defaultBlockState(), 3);
				}
			}
		}

		BlockState portalState = ${JavaModName}Blocks.${REGISTRYNAME}_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, axis);
		for (int width = 0; width < 2; ++width) {
			for (int height = 0; height < 3; ++height) {
				cursor.setWithOffset(bestPos, width * direction.getStepX(), height, width * direction.getStepZ());
				this.level.setBlock(cursor, portalState, 18);
				this.level.getPoiManager().add(cursor, poi);
			}
		}

		return Optional.of(new BlockUtil.FoundRectangle(bestPos.immutable(), 2, 3));
	}

	private boolean canHostFrame(BlockPos origin, BlockPos.MutableBlockPos cursor, Direction direction, int offset) {
		Direction sideways = direction.getClockWise();
		for (int width = -1; width < 3; ++width) {
			for (int height = -1; height < 4; ++height) {
				cursor.setWithOffset(origin, direction.getStepX() * width + sideways.getStepX() * offset, height,
						direction.getStepZ() * width + sideways.getStepZ() * offset);
				if (height < 0 && !this.level.getBlockState(cursor).isSolid())
					return false;
				if (height >= 0 && !this.canPortalReplaceBlock(cursor))
					return false;
			}
		}
		return true;
	}

	private boolean canPortalReplaceBlock(BlockPos.MutableBlockPos pos) {
		BlockState blockstate = this.level.getBlockState(pos);
		return blockstate.canBeReplaced() && blockstate.getFluidState().isEmpty();
	}
}

<#-- @formatter:on -->
