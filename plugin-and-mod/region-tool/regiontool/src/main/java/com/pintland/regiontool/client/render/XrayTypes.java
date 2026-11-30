package com.pintland.regiontool.client.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.pintland.regiontool.client.RegionToolClient;
import com.pintland.regiontool.client.ToolClient;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

/**
 * Line and face types drawn on top of everything, for a faint copy of the selection that shows
 * through blocks. Built from vanilla's own line and debug-fill pipelines with the depth test off.
 * If anything about them fails on some graphics setup, the tool simply goes without.
 */
final class XrayTypes {
    private XrayTypes() {}

    static RenderType lines;
    static RenderType quads;
    private static boolean tried;

    static boolean ready() {
        if (!tried) {
            tried = true;
            try {
                RenderPipeline lp = RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
                        .withLocation(Identifier.fromNamespaceAndPath(RegionToolClient.MOD_ID, "pipeline/xray_lines"))
                        .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
                        .withDepthWrite(false)
                        .build();
                lines = RenderType.create("pintland_regiontool_xray_lines",
                        RenderSetup.builder(lp).setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING).createRenderSetup());
                RenderPipeline qp = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                        .withLocation(Identifier.fromNamespaceAndPath(RegionToolClient.MOD_ID, "pipeline/xray_quads"))
                        .withCull(false)
                        .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
                        .withDepthWrite(false)
                        .build();
                quads = RenderType.create("pintland_regiontool_xray_quads", RenderSetup.builder(qp).sortOnUpload().createRenderSetup());
            } catch (Throwable t) {
                ToolClient.LOG.warn("See-through lines are not available, drawing without them: {}", t.toString());
                lines = null;
                quads = null;
            }
        }
        return lines != null && quads != null;
    }

    static void disable(Throwable t) {
        ToolClient.LOG.warn("See-through lines failed, turning them off: {}", t.toString());
        lines = null;
        quads = null;
    }
}
