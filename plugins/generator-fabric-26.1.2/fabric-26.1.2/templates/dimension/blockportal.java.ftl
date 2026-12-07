<#--
 # MCreator (https://mcreator.net/)
 # Copyright (C) 2012-2020, Pylo
 # Copyright (C) 2020-2023, Pylo, opensource contributors
 # 
 # This program is free software: you can redistribute it and/or modify
 # it under the terms of the GNU General Public License as published by
 # the Free Software Foundation, either version 3 of the License, or
 # (at your option) any later version.
 # 
 # This program is distributed in the hope that it will be useful,
 # but WITHOUT ANY WARRANTY; without even the implied warranty of
 # MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 # GNU General Public License for more details.
 # 
 # You should have received a copy of the GNU General Public License
 # along with this program.  If not, see <https://www.gnu.org/licenses/>.
 # 
 # Additional permission for code generator templates (*.ftl files)
 # 
 # As a special exception, you may create a larger work that contains part or 
 # all of the MCreator code generator templates (*.ftl files) and distribute 
 # that work under terms of your choice, so long as that work isn't itself a 
 # template for code generation. Alternatively, if you modify or redistribute 
 # the template itself, you may (at your option) remove this special exception, 
 # which will cause the template and the resulting code generator output files 
 # to be licensed under the GNU General Public License without this special 
 # exception.
-->

<#-- @formatter:off -->

<#include "../procedures.java.ftl">

package ${package}.block;

import org.slf4j.Logger;

<#-- Explicit port of the Minecraft 26.1.2 NetherPortalBlock travel logic: Fabric decompiles vanilla with CFR, so patching its source text is not reliable -->
public class ${name}PortalBlock extends NetherPortalBlock {

	private static final Logger LOGGER = LogUtils.getLogger();

	private static final ResourceKey<Level> DIMENSION = ResourceKey.create(Registries.DIMENSION, Identifier.parse("${modid}:${registryname}"));

	public static void portalSpawn(Level world, BlockPos pos) {
		Optional<${name}PortalShape> optional = ${name}PortalShape.findEmptyPortalShape(world, pos, Direction.Axis.X);
		if (optional.isPresent()) {
			optional.get().createPortalBlocks(world);
		}
	}

	public ${name}PortalBlock(BlockBehaviour.Properties properties) {
		super(properties.noCollision().randomTicks().pushReaction(PushReaction.BLOCK)
				.strength(-1.0F).sound(SoundType.GLASS).lightLevel(state -> ${data.portalLuminance}).noLootTable());
	}

	private ${name}Teleporter getTeleporter(ServerLevel level) {
		return new ${name}Teleporter(level);
	}

	@Override protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction directionToNeighbour,
			BlockPos neighbourPos, BlockState neighbourState, RandomSource random) {
		Direction.Axis updateAxis = directionToNeighbour.getAxis();
		Direction.Axis portalAxis = state.getValue(AXIS);
		boolean outsidePortalPlane = portalAxis != updateAxis && updateAxis.isHorizontal();
		if (outsidePortalPlane || neighbourState.is(this) || ${name}PortalShape.findAnyShape(level, pos, portalAxis).isComplete())
			return super.updateShape(state, level, ticks, pos, directionToNeighbour, neighbourPos, neighbourState, random);
		return Blocks.AIR.defaultBlockState();
	}

	@Override @Nullable public TeleportTransition getPortalDestination(ServerLevel world, Entity entity, BlockPos pos) {
		ResourceKey<Level> destinationKey = world.dimension() == DIMENSION ? Level.OVERWORLD : DIMENSION;
		ServerLevel destination = world.getServer().getLevel(destinationKey);
		if (destination == null)
			return null;
		boolean insideDimension = destination.dimension() == DIMENSION;
		WorldBorder worldBorder = destination.getWorldBorder();
		double scale = DimensionType.getTeleportationScale(world.dimensionType(), destination.dimensionType());
		BlockPos exitPos = worldBorder.clampToBounds(entity.getX() * scale, entity.getY(), entity.getZ() * scale);
		return this.getExitPortal(destination, entity, pos, exitPos, insideDimension, worldBorder);
	}

	@Nullable private TeleportTransition getExitPortal(ServerLevel world, Entity entity, BlockPos pos, BlockPos exitPos, boolean insideDimension, WorldBorder worldBorder) {
		${name}Teleporter teleporter = getTeleporter(world);
		Optional<BlockPos> existingPortal = teleporter.findClosestPortalPosition(exitPos, insideDimension, worldBorder);
		BlockUtil.FoundRectangle exitRectangle;
		TeleportTransition.PostTeleportTransition postTransition;
		if (existingPortal.isPresent()) {
			BlockPos portalPos = existingPortal.get();
			BlockState portalState = world.getBlockState(portalPos);
			exitRectangle = BlockUtil.getLargestRectangleAround(portalPos, portalState.getValue(BlockStateProperties.HORIZONTAL_AXIS), 21, Direction.Axis.Y, 21,
					candidate -> world.getBlockState(candidate) == portalState);
			postTransition = TeleportTransition.PLAY_PORTAL_SOUND.then(traveller -> traveller.placePortalTicket(portalPos));
		} else {
			Direction.Axis axis = entity.level().getBlockState(pos).getOptionalValue(AXIS).orElse(Direction.Axis.X);
			Optional<BlockUtil.FoundRectangle> createdPortal = teleporter.createPortal(exitPos, axis);
			if (createdPortal.isEmpty()) {
				LOGGER.error("Unable to create a portal, likely target out of worldborder");
				return null;
			}
			exitRectangle = createdPortal.get();
			postTransition = TeleportTransition.PLAY_PORTAL_SOUND.then(TeleportTransition.PLACE_PORTAL_TICKET);
		}
		return getDimensionTransitionFromExit(entity, pos, exitRectangle, world, postTransition);
	}

	private static TeleportTransition getDimensionTransitionFromExit(Entity entity, BlockPos pos, BlockUtil.FoundRectangle exitRectangle, ServerLevel world,
			TeleportTransition.PostTeleportTransition postTransition) {
		BlockState entryState = entity.level().getBlockState(pos);
		Direction.Axis axis;
		Vec3 relativePosition;
		if (entryState.hasProperty(BlockStateProperties.HORIZONTAL_AXIS)) {
			axis = entryState.getValue(BlockStateProperties.HORIZONTAL_AXIS);
			BlockUtil.FoundRectangle entryRectangle = BlockUtil.getLargestRectangleAround(pos, axis, 21, Direction.Axis.Y, 21,
					candidate -> entity.level().getBlockState(candidate) == entryState);
			relativePosition = entity.getRelativePortalPosition(axis, entryRectangle);
		} else {
			axis = Direction.Axis.X;
			relativePosition = new Vec3(0.5, 0, 0);
		}
		return createDimensionTransition(world, exitRectangle, axis, relativePosition, entity, postTransition);
	}

	private static TeleportTransition createDimensionTransition(ServerLevel world, BlockUtil.FoundRectangle exitRectangle, Direction.Axis entryAxis, Vec3 relativePosition,
			Entity entity, TeleportTransition.PostTeleportTransition postTransition) {
		BlockPos corner = exitRectangle.minCorner;
		Direction.Axis exitAxis = world.getBlockState(corner).getOptionalValue(BlockStateProperties.HORIZONTAL_AXIS).orElse(Direction.Axis.X);
		double rectangleWidth = exitRectangle.axis1Size;
		double rectangleHeight = exitRectangle.axis2Size;
		EntityDimensions dimensions = entity.getDimensions(entity.getPose());
		int rotation = entryAxis == exitAxis ? 0 : 90;
		double horizontalOffset = dimensions.width() / 2.0 + (rectangleWidth - dimensions.width()) * relativePosition.x();
		double verticalOffset = (rectangleHeight - dimensions.height()) * relativePosition.y();
		double depthOffset = 0.5 + relativePosition.z();
		boolean alongX = exitAxis == Direction.Axis.X;
		Vec3 exitPos = new Vec3(corner.getX() + (alongX ? horizontalOffset : depthOffset), corner.getY() + verticalOffset,
				corner.getZ() + (alongX ? depthOffset : horizontalOffset));
		Vec3 freePos = ${name}PortalShape.findCollisionFreePosition(exitPos, world, entity, dimensions);
		return new TeleportTransition(world, freePos, Vec3.ZERO, rotation, 0.0F, Relative.union(Relative.DELTA, Relative.ROTATION), postTransition);
	}

	@Override public int getPortalTransitionTime(ServerLevel world, Entity entity) {
		return 0;
	}

	@Override public Portal.Transition getLocalTransition() {
		return Portal.Transition.NONE;
	}

	@Override public void randomTick(BlockState blockstate, ServerLevel world, BlockPos pos, RandomSource random) {
	<#-- Do not call super to prevent ZOMBIFIED_PIGLINs from spawning -->
		<#if hasProcedure(data.onPortalTickUpdate)>
			<@procedureCode data.onPortalTickUpdate, {
				"x": "pos.getX()",
				"y": "pos.getY()",
				"z": "pos.getZ()",
				"world": "world",
				"blockstate": "blockstate"
			}/>
		</#if>
	}

	@Override public void animateTick(BlockState state, Level world, BlockPos pos, RandomSource random) {
		for (int i = 0; i < 4; i++) {
			double px = pos.getX() + random.nextFloat();
			double py = pos.getY() + random.nextFloat();
			double pz = pos.getZ() + random.nextFloat();
			double vx = (random.nextFloat() - 0.5) / 2.;
			double vy = (random.nextFloat() - 0.5) / 2.;
			double vz = (random.nextFloat() - 0.5) / 2.;
			int j = random.nextInt(4) - 1;
			if (world.getBlockState(pos.west()).getBlock() != this
					&& world.getBlockState(pos.east()).getBlock() != this) {
				px = pos.getX() + 0.5 + 0.25 * j;
				vx = random.nextFloat() * 2 * j;
			} else {
				pz = pos.getZ() + 0.5 + 0.25 * j;
				vz = random.nextFloat() * 2 * j;
			}
			world.addParticle(${data.portalParticles}, px, py, pz, vx, vy, vz);
		}

		<#if data.portalSound?? && data.portalSound.toString()?has_content>
		if (random.nextInt(110) == 0)
			world.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
					BuiltInRegistries.SOUND_EVENT.getValue(Identifier.parse("${data.portalSound}")), SoundSource.BLOCKS, 0.5f,
					random.nextFloat() * 0.4f + 0.8f, false);
		</#if>
	}

	<#if hasProcedure(data.portalUseCondition)>
	@Override protected void entityInside(BlockState state, Level world, BlockPos pos, Entity entity, InsideBlockEffectApplier effectApplier, boolean isPrecise) {
		if (<@procedureCode data.portalUseCondition, {
			"x": "pos.getX()",
			"y": "pos.getY()",
			"z": "pos.getZ()",
			"entity": "entity",
			"world": "world"
		}, false/>)
			super.entityInside(state, world, pos, entity, effectApplier, isPrecise);
	}
	</#if>

}

<#-- @formatter:on -->