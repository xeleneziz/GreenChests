package greenchests;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientBlockEntityEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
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

    private static final RenderPipeline THROUGH_WALLS = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath(ID, "pipeline/chests_through_walls"))
                    .withDepthStencilState(Optional.empty())
                    .build());

    private static final Vector4f COLOR_MODULATOR = new Vector4f(1f, 1f, 1f, 1f);
    private static final Vector3f MODEL_OFFSET = new Vector3f();
    private static final Matrix4f TEXTURE_MATRIX = new Matrix4f();
    // BIG_BUFFER_SIZE: один бокс = 24 вершины, SMALL буфера хватило бы только на пару сундуков.
    private static final StagedVertexBuffer STAGED_BUFFER =
            new StagedVertexBuffer(() -> "GreenChests Buffer", RenderType.BIG_BUFFER_SIZE);

    /** Все известные клиенту сундуки (обычные, ловушки, эндер). */
    private static final Set<BlockPos> CHESTS = ConcurrentHashMap.newKeySet();

    private volatile List<BlockPos> extracted = List.of();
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
        });
        ClientBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register((be, level) -> CHESTS.remove(be.getBlockPos()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> CHESTS.clear());

        LevelExtractionEvents.END_EXTRACTION.register(this::extract);
        LevelRenderEvents.BEFORE_RENDER_PASS.register(this::prepare);
        LevelRenderEvents.END_MAIN.register(ignored -> STAGED_BUFFER.endFrame());
    }

    private void extract(LevelExtractionContext context) {
        Minecraft mc = Minecraft.getInstance();
        if (!GreenChestsConfig.enabled || mc.player == null || CHESTS.isEmpty()) {
            this.extracted = List.of();
            return;
        }
        BlockPos me = mc.player.blockPosition();
        List<BlockPos> list = new ArrayList<>();
        for (BlockPos p : CHESTS) {
            if (p.distSqr(me) <= MAX_DIST_SQ) {
                list.add(p);
                if (list.size() >= MAX_CHESTS) break;
            }
        }
        this.extracted = list;
    }

    private void prepare(LevelTerrainRenderContext context) {
        List<BlockPos> chests = this.extracted;
        if (chests.isEmpty()) {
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
        for (BlockPos p : chests) {
            // модель сундука: 14/16 по ширине и глубине, 14/16 по высоте
            float x = p.getX(), y = p.getY(), z = p.getZ();
            box(matrix, builder,
                    x + 0.0625f, y, z + 0.0625f,
                    x + 0.9375f, y + 0.875f, z + 0.9375f,
                    0f, 1f, 0f, 0.6f);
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

    /** Вызывается из LevelRendererMixin после отрисовки полупрозрачной местности. */
    public void draw(RenderPass renderPass) {
        if (this.draw == null || !GreenChestsConfig.enabled) return;

        StagedVertexBuffer.ExecuteInfo info = STAGED_BUFFER.getExecuteInfo(this.draw);
        if (info == null) return;

        GpuBufferSlice dynamicTransforms = RenderSystem.getDynamicUniforms()
                .writeTransform(RenderSystem.getModelViewMatrixCopy(), COLOR_MODULATOR, MODEL_OFFSET, TEXTURE_MATRIX);

        renderPass.pushDebugGroup(() -> "GreenChests");
        renderPass.setPipeline(RenderSystem.getCompiledPipeline(THROUGH_WALLS));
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
