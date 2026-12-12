package greenchests;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientBlockEntityEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.DebugPrimitiveRenderPipelineVariant;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Рисует зелёные сплошные боксы на месте сундуков, сквозь стены.
 * Основан на официальном примере Fabric Docs "Rendering in the World" (26.3).
 */
public class GreenChestsClient implements ClientModInitializer {
    public static final String ID = "greenchests";
    private static GreenChestsClient instance;

    private static final int MAX_CHESTS = 2000;
    private static final double MAX_DIST_SQ = 128.0 * 128.0;
    private static final int PORTAL_SCAN_RADIUS = 32;
    private static final int PORTAL_SCAN_INTERVAL_TICKS = 20;

    private static final RenderPipeline THROUGH_WALLS = RenderPipelines.debugPrimitive(
            new RenderPipelines.DebugPrimitiveParameters(
                    new DebugPrimitiveRenderPipelineVariant("chests_through_walls", PrimitiveTopology.QUADS),
                    null
            )
    );

    private static final Vector4f COLOR_MODULATOR = new Vector4f(1f, 1f, 1f, 1f);
    private static final Vector3f MODEL_OFFSET = new Vector3f();
    private static final Matrix4f TEXTURE_MATRIX = new Matrix4f();
    // BIG_BUFFER_SIZE: один бокс = 24 вершины, SMALL буфера хватило бы только на пару сундуков.
    private static final StagedVertexBuffer STAGED_BUFFER =
            new StagedVertexBuffer(() -> "GreenChests Buffer", RenderType.BIG_BUFFER_SIZE);

    /** Все известные клиенту сундуки (обычные, ловушки, эндер). */
    private static final Set<BlockPos> CHESTS = ConcurrentHashMap.newKeySet();
    private static final Set<BlockPos> SPAWNERS = ConcurrentHashMap.newKeySet();
    private volatile List<BlockPos> portalFrames = List.of();
    private int lastPortalScanTick = Integer.MIN_VALUE;

    private volatile List<BlockPos> extracted = List.of();
    private volatile List<BlockPos> extractedSpawners = List.of();
    private StagedVertexBuffer.Draw draw;

    public static GreenChestsClient getInstance() {
        return instance;
    }

    @Override
    public void onInitializeClient() {
        instance = this;
        GreenChestsConfig.load();

        ClientBlockEntityEvents.BLOCK_ENTITY_LOAD.register((be, level) -> {
            if (be instanceof ChestBlockEntity || be instanceof EnderChestBlockEntity) {
                CHESTS.add(be.getBlockPos().immutable());
            }
            if (be instanceof SpawnerBlockEntity) {
                SPAWNERS.add(be.getBlockPos().immutable());
            }
        });
        ClientBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register((be, level) -> {
            CHESTS.remove(be.getBlockPos());
            SPAWNERS.remove(be.getBlockPos());
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> { CHESTS.clear(); SPAWNERS.clear(); portalFrames = List.of(); extractedSpawners = List.of(); lastPortalScanTick = Integer.MIN_VALUE; });

        LevelExtractionEvents.END_EXTRACTION.register(this::extract);
        LevelRenderEvents.BEFORE_RENDER_PASS.register(this::prepare);
        // Use the supported Fabric 26.4 event instead of injecting into LevelRenderer internals.
        LevelRenderEvents.AFTER_TRANSLUCENT_TERRAIN.register(context -> this.draw(context.renderPass()));
        // End the staged buffer only after the render pass has closed.
        LevelRenderEvents.AFTER_RENDER_PASS.register(ignored -> STAGED_BUFFER.endFrame());
    }

    private void extract(LevelExtractionContext context) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            this.extracted = List.of();
            this.extractedSpawners = List.of();
            this.portalFrames = List.of();
            return;
        }
        BlockPos me = mc.player.blockPosition();
        if (GreenChestsConfig.portalFramesEnabled && mc.level.dimension() == Level.END && (lastPortalScanTick == Integer.MIN_VALUE || mc.player.tickCount - lastPortalScanTick >= PORTAL_SCAN_INTERVAL_TICKS)) {
            this.portalFrames = findNearbyPortalFrames(mc, me);
            lastPortalScanTick = mc.player.tickCount;
        } else if (!GreenChestsConfig.portalFramesEnabled || mc.level.dimension() != Level.END) {
            this.portalFrames = List.of();
        }
        List<BlockPos> list = new ArrayList<>();
        if (GreenChestsConfig.chestsEnabled) for (BlockPos p : CHESTS) {
            if (p.distSqr(me) <= MAX_DIST_SQ) {
                list.add(p);
                if (list.size() >= MAX_CHESTS) break;
            }
        }
        this.extracted = list;
        List<BlockPos> spawnerList = new ArrayList<>();
        if (GreenChestsConfig.spawnersEnabled) for (BlockPos p : SPAWNERS) {
            if (p.distSqr(me) <= MAX_DIST_SQ) {
                spawnerList.add(p);
                if (spawnerList.size() >= MAX_CHESTS) break;
            }
        }
        this.extractedSpawners = spawnerList;
    }

    private static List<BlockPos> findNearbyPortalFrames(Minecraft mc, BlockPos center) {
        List<BlockPos> found = new ArrayList<>();
        int radius = PORTAL_SCAN_RADIUS;
        int minY = Math.max(mc.level.getMinY(), center.getY() - radius);
        int maxY = Math.min(mc.level.getMaxY() - 1, center.getY() + radius);
        for (int x = center.getX() - radius; x <= center.getX() + radius; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = center.getZ() - radius; z <= center.getZ() + radius; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (mc.level.getBlockState(pos).is(Blocks.END_PORTAL_FRAME)) found.add(pos.immutable());
                }
            }
        }
        return found;
    }

    private void prepare(LevelTerrainRenderContext context) {
        List<BlockPos> chests = this.extracted;
        List<BlockPos> spawners = this.extractedSpawners;
        List<BlockPos> frames = this.portalFrames;
        if (chests.isEmpty() && spawners.isEmpty() && frames.isEmpty()) {
            this.draw = null;
            return;
        }

        RenderPipeline pipeline = THROUGH_WALLS;
        VertexFormat formatBinding = pipeline.getVertexFormatBinding(0);
        assert formatBinding != null;

        PrimitiveTopology primitive = pipeline.getPrimitiveTopology();
        StagedVertexBuffer.Draw newDraw = STAGED_BUFFER.appendDraw(formatBinding, primitive,
                primitive == PrimitiveTopology.QUADS ? RenderSystem.getProjectionType().vertexSorting() : null);

        Matrix4f matrix = new Matrix4f();
        Vec3 camera = context.levelState().cameraRenderState.pos;
        matrix.translate((float) -camera.x, (float) -camera.y, (float) -camera.z);

        VertexConsumer builder = STAGED_BUFFER.getVertexBuilder(newDraw);
        var level = Minecraft.getInstance().level;
        for (BlockPos p : chests) {
            var state = level.getBlockState(p);
            if (!state.hasProperty(ChestBlock.TYPE)) continue;

            ChestType type = state.getValue(ChestBlock.TYPE);
            float y = p.getY();

            if (type == ChestType.SINGLE) {
                float x = p.getX(), z = p.getZ();
                box(matrix, builder, x + 0.0625f, y, z + 0.0625f,
                        x + 0.9375f, y + 0.875f, z + 0.9375f, 0f, 1f, 0f, 0.6f);
                continue;
            }

            // У двойного сундука две половины, но рисуем один общий бокс.
            // RIGHT пропускаем, чтобы не получить второй отдельный бокс.
            if (type == ChestType.RIGHT) continue;

            BlockPos partnerPos = ChestBlock.getConnectedBlockPos(p, state);
            var partnerState = level.getBlockState(partnerPos);
            if (!partnerState.is(state.getBlock())
                    || !partnerState.hasProperty(ChestBlock.TYPE)
                    || partnerState.getValue(ChestBlock.TYPE) != ChestType.RIGHT
                    || partnerState.getValue(ChestBlock.FACING) != state.getValue(ChestBlock.FACING)) {
                // Если соседняя половина ещё не загружена/не найдена, показываем текущую часть.
                float x = p.getX(), z = p.getZ();
                box(matrix, builder, x + 0.0625f, y, z + 0.0625f,
                        x + 0.9375f, y + 0.875f, z + 0.9375f, 0.82f, 0.25f, 0.72f, 0.72f);
                continue;
            }

            float x0 = Math.min(p.getX(), partnerPos.getX()) + 0.0625f;
            float x1 = Math.max(p.getX(), partnerPos.getX()) + 0.9375f;
            float z0 = Math.min(p.getZ(), partnerPos.getZ()) + 0.0625f;
            float z1 = Math.max(p.getZ(), partnerPos.getZ()) + 0.9375f;
            box(matrix, builder, x0, y, z0, x1, y + 0.875f, z1, 0.82f, 0.25f, 0.72f, 0.72f);
        }
        for (BlockPos p : spawners) {
            float x = p.getX(), y = p.getY(), z = p.getZ();
            box(matrix, builder, x, y, z, x + 1f, y + 1f, z + 1f, 1f, 0.58f, 0.08f, 0.78f);
        }
        for (BlockPos p : frames) {
            float x = p.getX(), y = p.getY(), z = p.getZ();
            box(matrix, builder, x, y, z, x + 1f, y + 1f, z + 1f, 0.12f, 0.48f, 1f, 0.72f);
        }

        STAGED_BUFFER.upload();
        this.draw = newDraw;
    }

    private static void box(Matrix4fc m, VertexConsumer b,
                            float x0, float y0, float z0, float x1, float y1, float z1,
                            float r, float g, float bl, float a) {
        // south
        b.addVertex(m, x0, y0, z1).setColor(r, g, bl, a);
        b.addVertex(m, x1, y0, z1).setColor(r, g, bl, a);
        b.addVertex(m, x1, y1, z1).setColor(r, g, bl, a);
        b.addVertex(m, x0, y1, z1).setColor(r, g, bl, a);
        // north
        b.addVertex(m, x1, y0, z0).setColor(r, g, bl, a);
        b.addVertex(m, x0, y0, z0).setColor(r, g, bl, a);
        b.addVertex(m, x0, y1, z0).setColor(r, g, bl, a);
        b.addVertex(m, x1, y1, z0).setColor(r, g, bl, a);
        // west
        b.addVertex(m, x0, y0, z0).setColor(r, g, bl, a);
        b.addVertex(m, x0, y0, z1).setColor(r, g, bl, a);
        b.addVertex(m, x0, y1, z1).setColor(r, g, bl, a);
        b.addVertex(m, x0, y1, z0).setColor(r, g, bl, a);
        // east
        b.addVertex(m, x1, y0, z1).setColor(r, g, bl, a);
        b.addVertex(m, x1, y0, z0).setColor(r, g, bl, a);
        b.addVertex(m, x1, y1, z0).setColor(r, g, bl, a);
        b.addVertex(m, x1, y1, z1).setColor(r, g, bl, a);
        // top
        b.addVertex(m, x0, y1, z1).setColor(r, g, bl, a);
        b.addVertex(m, x1, y1, z1).setColor(r, g, bl, a);
        b.addVertex(m, x1, y1, z0).setColor(r, g, bl, a);
        b.addVertex(m, x0, y1, z0).setColor(r, g, bl, a);
        // bottom
        b.addVertex(m, x0, y0, z0).setColor(r, g, bl, a);
        b.addVertex(m, x1, y0, z0).setColor(r, g, bl, a);
        b.addVertex(m, x1, y0, z1).setColor(r, g, bl, a);
        b.addVertex(m, x0, y0, z1).setColor(r, g, bl, a);
    }

    /** Вызывается из Fabric AFTER_TRANSLUCENT_TERRAIN render event. */
    public void draw(RenderPass renderPass) {
        if (this.draw == null) return;

        StagedVertexBuffer.ExecuteInfo info = STAGED_BUFFER.getExecuteInfo(this.draw);
        if (info == null) return;

        GpuBufferSlice dynamicTransforms = RenderSystem.getDynamicUniforms()
                .writeTransform(RenderSystem.getModelViewMatrixCopy(), COLOR_MODULATOR, MODEL_OFFSET, TEXTURE_MATRIX);

        renderPass.pushDebugGroup(() -> "GreenChests");
        renderPass.setPipeline(RenderSystem.getCompiledPipeline(THROUGH_WALLS, renderPass.activeSubpass()));
        RenderSystem.bindDefaultUniforms(renderPass);
        renderPass.setUniform("DynamicTransforms", dynamicTransforms);
        renderPass.setVertexBuffer(0, info.vertexBuffer().slice());
        renderPass.setIndexBuffer(info.indexBuffer(), info.indexType());
        renderPass.drawIndexed(info.indexCount(), 1, info.firstIndex(), info.baseVertex(), 0);
        renderPass.popDebugGroup();
    }

    public static void close() {
        STAGED_BUFFER.close();
    }
}
