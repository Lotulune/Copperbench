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

<#-- Explicit port of the Minecraft 1.20.1 portal travel logic: Fabric decompiles vanilla with CFR, so patching its source text is not reliable -->
public class ${name}PortalBlock extends NetherPortalBlock {

	private static final Logger LOGGER = LogUtils.getLogger();

	private static final ResourceKey<Level> DIMENSION = ResourceKey.create(Registries.DIMENSION, new ResourceLocation("${modid}:${registryname}"));

	public static void portalSpawn(Level world, BlockPos pos) {
		Optional<${name}PortalShape> optional = ${name}PortalShape.findEmptyPortalShape(world, pos, Direction.Axis.X);
		if (optional.isPresent()) {
			optional.get().createPortalBlocks();
		}
	}

	public ${name}PortalBlock() {
		super(BlockBehaviour.Properties.of().noCollission().randomTicks().pushReaction(PushReaction.BLOCK)
				.strength(-1.0F).sound(SoundType.GLASS).lightLevel(state -> ${data.portalLuminance}).noLootTable());
	}

	private ${name}Teleporter getTeleporter(ServerLevel level) {
		return new ${name}Teleporter(level);
	}

	@Override public BlockState updateShape(BlockState state, Direction facing, BlockState facingState, LevelAccessor world, BlockPos pos, BlockPos facingPos) {
		Direction.Axis facingAxis = facing.getAxis();
		Direction.Axis portalAxis = state.getValue(AXIS);
		boolean outsidePortalPlane = portalAxis != facingAxis && facingAxis.isHorizontal();
		if (outsidePortalPlane || facingState.is(this) || new ${name}PortalShape(world, pos, portalAxis).isComplete())
			return super.updateShape(state, facing, facingState, world, pos, facingPos);
		return Blocks.AIR.defaultBlockState();
	}

	<#-- Vanilla 1.20.1 portal blocks always lead to the Nether, so this block sends entities to its own dimension -->
	@Override public void entityInside(BlockState state, Level world, BlockPos pos, Entity entity) {
		if (!(world instanceof ServerLevel serverLevel) || entity.isPassenger() || entity.isVehicle() || !entity.canChangeDimensions())
			return;
		<#if hasProcedure(data.portalUseCondition)>
		if (!(<@procedureCode data.portalUseCondition, {
			"x": "pos.getX()",
			"y": "pos.getY()",
			"z": "pos.getZ()",
			"entity": "entity",
			"world": "world"
		}, false/>))
			return;
		</#if>
		if (entity.isOnPortalCooldown()) {
			entity.setPortalCooldown();
			return;
		}
		entity.setPortalCooldown();
		ResourceKey<Level> destinationKey = serverLevel.dimension() == DIMENSION ? Level.OVERWORLD : DIMENSION;
		ServerLevel destination = serverLevel.getServer().getLevel(destinationKey);
		if (destination == null)
			return;
		PortalInfo portalInfo = this.getPortalInfo(serverLevel, destination, entity, pos);
		if (portalInfo != null)
			net.fabricmc.fabric.api.dimension.v1.FabricDimensions.teleport(entity, destination, portalInfo);
	}

	@Nullable private PortalInfo getPortalInfo(ServerLevel world, ServerLevel destination, Entity entity, BlockPos pos) {
		boolean insideDimension = destination.dimension() == DIMENSION;
		WorldBorder worldBorder = destination.getWorldBorder();
		double scale = DimensionType.getTeleportationScale(world.dimensionType(), destination.dimensionType());
		BlockPos exitPos = worldBorder.clampToBounds(entity.getX() * scale, entity.getY(), entity.getZ() * scale);
		${name}Teleporter teleporter = getTeleporter(destination);
		Optional<BlockUtil.FoundRectangle> exitRectangle = teleporter.findPortalAround(exitPos, insideDimension, worldBorder);
		<#-- Like vanilla 1.20.1, only players create a missing exit portal -->
		if (exitRectangle.isEmpty() && entity instanceof ServerPlayer) {
			Direction.Axis axis = world.getBlockState(pos).getOptionalValue(AXIS).orElse(Direction.Axis.X);
			exitRectangle = teleporter.createPortal(exitPos, axis);
			if (exitRectangle.isEmpty())
				LOGGER.error("Unable to create a portal, likely target out of worldborder");
		}
		if (exitRectangle.isEmpty())
			return null;
		BlockState entryState = world.getBlockState(pos);
		Direction.Axis axis;
		Vec3 relativePosition;
		if (entryState.hasProperty(BlockStateProperties.HORIZONTAL_AXIS)) {
			axis = entryState.getValue(BlockStateProperties.HORIZONTAL_AXIS);
			BlockUtil.FoundRectangle entryRectangle = BlockUtil.getLargestRectangleAround(pos, axis, 21, Direction.Axis.Y, 21,
					candidate -> world.getBlockState(candidate) == entryState);
			relativePosition = PortalShape.getRelativePosition(entryRectangle, axis, entity.position(), entity.getDimensions(entity.getPose()));
		} else {
			axis = Direction.Axis.X;
			relativePosition = new Vec3(0.5, 0, 0);
		}
		return createPortalInfo(destination, exitRectangle.get(), axis, relativePosition, entity, entity.getDeltaMovement(), entity.getYRot(), entity.getXRot());
	}

	private static PortalInfo createPortalInfo(ServerLevel world, BlockUtil.FoundRectangle exitRectangle, Direction.Axis entryAxis, Vec3 relativePosition,
			Entity entity, Vec3 speed, float yRot, float xRot) {
		BlockPos corner = exitRectangle.minCorner;
		Direction.Axis exitAxis = world.getBlockState(corner).getOptionalValue(BlockStateProperties.HORIZONTAL_AXIS).orElse(Direction.Axis.X);
		double rectangleWidth = exitRectangle.axis1Size;
		double rectangleHeight = exitRectangle.axis2Size;
		EntityDimensions dimensions = entity.getDimensions(entity.getPose());
		int rotation = entryAxis == exitAxis ? 0 : 90;
		Vec3 exitSpeed = entryAxis == exitAxis ? speed : new Vec3(speed.z, speed.y, -speed.x);
		double horizontalOffset = dimensions.width / 2.0 + (rectangleWidth - dimensions.width) * relativePosition.x();
		double verticalOffset = (rectangleHeight - dimensions.height) * relativePosition.y();
		double depthOffset = 0.5 + relativePosition.z();
		boolean alongX = exitAxis == Direction.Axis.X;
		Vec3 exitPos = new Vec3(corner.getX() + (alongX ? horizontalOffset : depthOffset), corner.getY() + verticalOffset,
				corner.getZ() + (alongX ? depthOffset : horizontalOffset));
		Vec3 freePos = ${name}PortalShape.findCollisionFreePosition(exitPos, world, entity, dimensions);
		return new PortalInfo(freePos, exitSpeed, yRot + rotation, xRot);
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
					BuiltInRegistries.SOUND_EVENT.get(new ResourceLocation("${data.portalSound}")), SoundSource.BLOCKS, 0.5f,
					random.nextFloat() * 0.4f + 0.8f, false);
		</#if>
	}

}

<#-- @formatter:on -->
