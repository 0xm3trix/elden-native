// Self-contained, subgroup-free Vulkan 2x Optical-Flow Frame Generator (vka_optflow.c, MIT).
// Modeled on AMD FidelityFX FSR 3 Optical Flow using pure UBWC-friendly fullscreen fragment passes:
//   1. Copy game window crop -> double-buffered RGBA8 input (prev / curr)
//   2. 4-level R16F luma pyramid (of_luma + 3x of_down, LOAD_OP_DONT_CARE for Adreno GMEM/UBWC)
//   3. 4-level coarse-to-fine symmetric midpoint optical flow (of_flow: 5-tap patch SAD + parabolic sub-pixel)
//   4. Edge-preserving bilateral flow smoothing (of_smooth)
//   5. Occlusion-aware & Elden Ring HUD-protected midpoint synthesis at t=0.5 (of_interp -> out[k])
// Runs strictly BEFORE present_one() / Late Frame Warp so pipeline order is always:
//   [Base 3D Render] -> [Builtin 2x Optical-Flow FG] -> [HUD-Masked Late Frame Warp] -> [ovl_draw] -> [vkQueuePresentKHR]
// Independent toggle: DM_VK_FRAME_GEN=0|1 (default 0 / off, live-tunable, zero external DLL required).
#if defined(__ANDROID__)
#include "vka.h"
#include "vk_android.h"
#include "../../host/dm_input.h"
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#if __has_include("vka_frame_warp_fs_vert_spv.h") && __has_include("vka_of_luma_spv.h") && \
    __has_include("vka_of_down_spv.h") && __has_include("vka_of_flow_spv.h") && \
    __has_include("vka_of_smooth_spv.h") && __has_include("vka_of_interp_spv.h")
#include "vka_frame_warp_fs_vert_spv.h"
#include "vka_of_luma_spv.h"
#include "vka_of_down_spv.h"
#include "vka_of_flow_spv.h"
#include "vka_of_smooth_spv.h"
#include "vka_of_interp_spv.h"
#define VKA_HAS_OPTFLOW 1
#endif

#ifndef VKA_HAS_OPTFLOW
int vka_of_frame(uint64_t serial, const int *crop, double period, uint64_t fence, int format, vka_img **gen, double *hold, double *out_period) {
    (void)serial; (void)crop; (void)period; (void)fence; (void)format; (void)gen;
    *hold = 0; *out_period = 0;
    return 0;
}
#else

enum { NOF = 3, OF_LVLS = 4, OF_SETS_PER_SLOT = 10 };

typedef struct {
    VkImage img;
    VkDeviceMemory mem;
    VkImageView view;
    uint32_t w, h;
} of_tex;

static struct {
    int state; // 0 = uninit, 1 = ready, -1 = unsupported
    VkDescriptorSetLayout dsl;
    VkPipelineLayout lay;
    VkDescriptorPool dpool;
    VkDescriptorSet set[NOF][OF_SETS_PER_SLOT];
    VkSampler lin_smp;
    VkPipeline p_luma, p_down, p_flow, p_smooth, p_interp;

    // Chain resources (sized to picture extent e)
    int built;
    VkExtent2D ext;
    of_tex in[2];                  // double-buffered full-res RGBA8 inputs (GENERAL)
    of_tex luma[2][OF_LVLS];       // R16F 4-level luma pyramids (W/4 .. W/32)
    of_tex flow[OF_LVLS];          // RGBA16F 4-level midpoint optical flow
    of_tex flow_sm;                // RGBA16F edge-smoothed Level 0 flow
    vka_img *out[NOF];             // per-slot RGBA8 generated frame (vka_img for present_one)
    VkImageView out_view[NOF];

    // Zero-stall 40x23 still-scene probe (skips all flow + 1080p interp passes on menus/dialogue/idle scenes)
    VkBuffer probe_buf;
    VkDeviceMemory probe_mem;
    uint8_t *probe_map;
    uint8_t *probe_prev;
    uint32_t probe_w, probe_h, probe_stride;
    int probe_have_prev, still_streak;
    uint32_t still_skipped;

    VkCommandPool cpool;
    struct {
        VkCommandBuffer cb;
        VkFence fence;
        vka_img *held;
        int timed;
        int probed;
    } fr[NOF];
    unsigned fi;
    uint64_t count;
    double last_t, ema_int, out_period, longer_since;

    // GPU timestamp profiling
    int ts_ok;
    VkQueryPool qp;
    PFN_vkCmdResetQueryPool ts_reset;
    PFN_vkCmdWriteTimestamp ts_write;
    PFN_vkGetQueryPoolResults ts_get;
    double ts_tick;
    unsigned ts_n;
    double ts_sum, ts_max;
} OF;

static double of_mono_s(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return (double)t.tv_sec + (double)t.tv_nsec / 1e9;
}

static int of_tex_new(of_tex *t, uint32_t w, uint32_t h, VkFormat fmt, VkImageUsageFlags usage) {
    memset(t, 0, sizeof *t);
    t->w = w ? w : 1;
    t->h = h ? h : 1;
    VkImageCreateInfo ci = {
        VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO,
        .imageType = VK_IMAGE_TYPE_2D, .format = fmt, .extent = {t->w, t->h, 1},
        .mipLevels = 1, .arrayLayers = 1, .samples = VK_SAMPLE_COUNT_1_BIT,
        .tiling = VK_IMAGE_TILING_OPTIMAL, .usage = usage,
    };
    VkResult r = vk.vkCreateImage(V.dev, &ci, NULL, &t->img);
    VkMemoryRequirements mr = {0};
    if (!r) vk.vkGetImageMemoryRequirements(V.dev, t->img, &mr);
    uint32_t mt = r ? UINT32_MAX : vka_mem_type(mr.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, 0);
    VkMemoryAllocateInfo ai = {VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, .allocationSize = mr.size, .memoryTypeIndex = mt};
    if (!r && mt == UINT32_MAX) r = VK_ERROR_OUT_OF_DEVICE_MEMORY;
    if (!r) r = vk.vkAllocateMemory(V.dev, &ai, NULL, &t->mem);
    if (!r) r = vk.vkBindImageMemory(V.dev, t->img, t->mem, 0);
    VkImageViewCreateInfo vi = {
        VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO, .image = t->img, .viewType = VK_IMAGE_VIEW_TYPE_2D,
        .format = fmt, .subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1},
    };
    if (!r) r = vk.vkCreateImageView(V.dev, &vi, NULL, &t->view);
    if (r) {
        VRED("optflow_fg: texture %ux%u fmt %d failed (%d)", t->w, t->h, fmt, r);
        if (t->view) vk.vkDestroyImageView(V.dev, t->view, NULL);
        if (t->img) vk.vkDestroyImage(V.dev, t->img, NULL);
        if (t->mem) vk.vkFreeMemory(V.dev, t->mem, NULL);
        memset(t, 0, sizeof *t);
        return 0;
    }
    return 1;
}

static void of_tex_free(of_tex *t) {
    if (t->view) vk.vkDestroyImageView(V.dev, t->view, NULL);
    if (t->img) vk.vkDestroyImage(V.dev, t->img, NULL);
    if (t->mem) vk.vkFreeMemory(V.dev, t->mem, NULL);
    memset(t, 0, sizeof *t);
}

static vka_img *of_out_new(VkExtent2D e, int slot, VkImageView *view_out) {
    vka_img *im = calloc(1, sizeof *im);
    if (!im) return NULL;
    im->serial = 0xF7000000ull + (uint64_t)slot;
    im->refs = 1; im->inited = 1; im->gpu_owned = 1;
    im->f = (vka_fmt){VK_FORMAT_R8G8B8A8_UNORM, VK_FORMAT_R8G8B8A8_UNORM, 0, 0, 4, 1, 1};
    im->d.target = NVN_TEXTURE_TARGET_2D; im->d.width = e.width; im->d.height = e.height;
    im->usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    im->aspect = VK_IMAGE_ASPECT_COLOR_BIT;
    im->w = e.width; im->h = e.height; im->depth = im->layers = im->levels = im->samples = 1;
    VkImageCreateInfo ci = {
        VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO, .imageType = VK_IMAGE_TYPE_2D, .format = im->f.vk,
        .extent = {e.width, e.height, 1}, .mipLevels = 1, .arrayLayers = 1, .samples = VK_SAMPLE_COUNT_1_BIT,
        .tiling = VK_IMAGE_TILING_OPTIMAL, .usage = im->usage,
    };
    VkResult r = vk.vkCreateImage(V.dev, &ci, NULL, &im->img);
    VkMemoryRequirements mr = {0};
    if (!r) vk.vkGetImageMemoryRequirements(V.dev, im->img, &mr);
    uint32_t mt = r ? UINT32_MAX : vka_mem_type(mr.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, 0);
    VkMemoryAllocateInfo ai = {VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, .allocationSize = mr.size, .memoryTypeIndex = mt};
    if (!r && mt == UINT32_MAX) r = VK_ERROR_OUT_OF_DEVICE_MEMORY;
    if (!r) r = vk.vkAllocateMemory(V.dev, &ai, NULL, &im->m.dm);
    if (!r) r = vk.vkBindImageMemory(V.dev, im->img, im->m.dm, 0);
    VkImageViewCreateInfo vi = {
        VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO, .image = im->img, .viewType = VK_IMAGE_VIEW_TYPE_2D,
        .format = im->f.vk, .subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1},
    };
    if (!r) r = vk.vkCreateImageView(V.dev, &vi, NULL, view_out);
    if (r) {
        VRED("optflow_fg: out image %ux%u failed (%d)", e.width, e.height, r);
        vka_tex_drop(im);
        return NULL;
    }
    return im;
}

static VkPipeline of_make_pipe(const uint32_t *frag, size_t fsize, VkFormat fmt) {
    VkShaderModule sm[2] = {0};
    VkPipeline p = VK_NULL_HANDLE;
    VkShaderModuleCreateInfo mv = {VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO, .codeSize = sizeof vka_frame_warp_fs_vert, .pCode = vka_frame_warp_fs_vert};
    VkShaderModuleCreateInfo mf = {VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO, .codeSize = fsize, .pCode = frag};
    VkResult r = vk.vkCreateShaderModule(V.dev, &mv, NULL, &sm[0]);
    if (!r) r = vk.vkCreateShaderModule(V.dev, &mf, NULL, &sm[1]);
    VkPipelineShaderStageCreateInfo st[2] = {
        {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, .stage = VK_SHADER_STAGE_VERTEX_BIT, .module = sm[0], .pName = "main"},
        {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, .stage = VK_SHADER_STAGE_FRAGMENT_BIT, .module = sm[1], .pName = "main"},
    };
    VkPipelineVertexInputStateCreateInfo vi = {VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO};
    VkPipelineInputAssemblyStateCreateInfo ia = {VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO, .topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST};
    VkPipelineViewportStateCreateInfo vp = {VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO, .viewportCount = 1, .scissorCount = 1};
    VkPipelineRasterizationStateCreateInfo rs = {VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO, .polygonMode = VK_POLYGON_MODE_FILL, .cullMode = VK_CULL_MODE_NONE, .lineWidth = 1};
    VkPipelineMultisampleStateCreateInfo ms = {VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO, .rasterizationSamples = VK_SAMPLE_COUNT_1_BIT};
    VkPipelineColorBlendAttachmentState cba = {.colorWriteMask = 0xf};
    VkPipelineColorBlendStateCreateInfo cbs = {VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO, .attachmentCount = 1, .pAttachments = &cba};
    VkDynamicState dyn[2] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR};
    VkPipelineDynamicStateCreateInfo ds = {VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO, .dynamicStateCount = 2, .pDynamicStates = dyn};
    VkPipelineRenderingCreateInfo rci = {VK_STRUCTURE_TYPE_PIPELINE_RENDERING_CREATE_INFO, .colorAttachmentCount = 1, .pColorAttachmentFormats = &fmt};
    VkGraphicsPipelineCreateInfo gi = {
        VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO, .pNext = &rci, .stageCount = 2, .pStages = st,
        .pVertexInputState = &vi, .pInputAssemblyState = &ia, .pViewportState = &vp, .pRasterizationState = &rs,
        .pMultisampleState = &ms, .pColorBlendState = &cbs, .pDynamicState = &ds, .layout = OF.lay,
    };
    if (!r) r = vk.vkCreateGraphicsPipelines(V.dev, VK_NULL_HANDLE, 1, &gi, NULL, &p);
    for (int i = 0; i < 2; i++) if (sm[i]) vk.vkDestroyShaderModule(V.dev, sm[i], NULL);
    if (r) { VRED("optflow_fg: pipeline fmt %d failed (%d)", fmt, r); return VK_NULL_HANDLE; }
    return p;
}

static int of_init_once(void) {
    if (OF.state) return OF.state > 0;
    OF.state = -1;
    VkFormat req_fmts[3] = {VK_FORMAT_R8G8B8A8_UNORM, VK_FORMAT_R16_SFLOAT, VK_FORMAT_R16G16B16A16_SFLOAT};
    for (int i = 0; i < 3; i++) {
        VkFormatProperties fp;
        vk.vkGetPhysicalDeviceFormatProperties(V.pd, req_fmts[i], &fp);
        VkFormatFeatureFlags need = VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT;
        if ((fp.optimalTilingFeatures & need) != need) {
            VRED("optflow_fg: GPU lacks color-attachment + linear-sample support for VkFormat %d", req_fmts[i]);
            return 0;
        }
    }
    VkDescriptorSetLayoutBinding b[3] = {
        {0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_FRAGMENT_BIT, NULL},
        {1, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_FRAGMENT_BIT, NULL},
        {2, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_FRAGMENT_BIT, NULL},
    };
    VkDescriptorSetLayoutCreateInfo dl = {VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO, .bindingCount = 3, .pBindings = b};
    VkPushConstantRange pc = {VK_SHADER_STAGE_FRAGMENT_BIT, 0, 32};
    VkDescriptorPoolSize ps = {VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 3 * NOF * OF_SETS_PER_SLOT};
    VkDescriptorPoolCreateInfo pi = {VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO, .maxSets = NOF * OF_SETS_PER_SLOT, .poolSizeCount = 1, .pPoolSizes = &ps};
    VkSamplerCreateInfo si = {
        VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO, .magFilter = VK_FILTER_LINEAR, .minFilter = VK_FILTER_LINEAR,
        .addressModeU = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE, .addressModeV = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE,
        .addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE, .maxLod = 0.25f,
    };
    VkResult r = vk.vkCreateDescriptorSetLayout(V.dev, &dl, NULL, &OF.dsl);
    VkPipelineLayoutCreateInfo li = {VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO, .setLayoutCount = 1, .pSetLayouts = &OF.dsl, .pushConstantRangeCount = 1, .pPushConstantRanges = &pc};
    if (!r) r = vk.vkCreatePipelineLayout(V.dev, &li, NULL, &OF.lay);
    if (!r) r = vk.vkCreateDescriptorPool(V.dev, &pi, NULL, &OF.dpool);
    VkDescriptorSetLayout dsls[NOF * OF_SETS_PER_SLOT];
    for (int i = 0; i < NOF * OF_SETS_PER_SLOT; i++) dsls[i] = OF.dsl;
    VkDescriptorSetAllocateInfo ai = {VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO, .descriptorPool = OF.dpool, .descriptorSetCount = NOF * OF_SETS_PER_SLOT, .pSetLayouts = dsls};
    if (!r) r = vk.vkAllocateDescriptorSets(V.dev, &ai, &OF.set[0][0]);
    if (!r) r = vk.vkCreateSampler(V.dev, &si, NULL, &OF.lin_smp);
    if (r) { VRED("optflow_fg: descriptor/layout/sampler init failed (%d)", r); return 0; }

    OF.p_luma   = of_make_pipe(vka_of_luma_frag,   sizeof vka_of_luma_frag,   VK_FORMAT_R8G8B8A8_UNORM);
    OF.p_down   = of_make_pipe(vka_of_down_frag,   sizeof vka_of_down_frag,   VK_FORMAT_R8G8B8A8_UNORM);
    OF.p_flow   = of_make_pipe(vka_of_flow_frag,   sizeof vka_of_flow_frag,   VK_FORMAT_R16G16B16A16_SFLOAT);
    OF.p_smooth = of_make_pipe(vka_of_smooth_frag, sizeof vka_of_smooth_frag, VK_FORMAT_R16G16B16A16_SFLOAT);
    OF.p_interp = of_make_pipe(vka_of_interp_frag, sizeof vka_of_interp_frag, VK_FORMAT_R8G8B8A8_UNORM);
    if (!OF.p_luma || !OF.p_down || !OF.p_flow || !OF.p_smooth || !OF.p_interp) return 0;

    // Optional GPU timestamp query pool
    PFN_vkCreateQueryPool qcreate = (PFN_vkCreateQueryPool)vk.vkGetDeviceProcAddr(V.dev, "vkCreateQueryPool");
    OF.ts_reset = (PFN_vkCmdResetQueryPool)vk.vkGetDeviceProcAddr(V.dev, "vkCmdResetQueryPool");
    OF.ts_write = (PFN_vkCmdWriteTimestamp)vk.vkGetDeviceProcAddr(V.dev, "vkCmdWriteTimestamp");
    OF.ts_get   = (PFN_vkGetQueryPoolResults)vk.vkGetDeviceProcAddr(V.dev, "vkGetQueryPoolResults");
    VkQueryPoolCreateInfo qci = {VK_STRUCTURE_TYPE_QUERY_POOL_CREATE_INFO, .queryType = VK_QUERY_TYPE_TIMESTAMP, .queryCount = 2 * NOF};
    if (qcreate && OF.ts_reset && OF.ts_write && OF.ts_get && V.props.limits.timestampPeriod > 0 && !qcreate(V.dev, &qci, NULL, &OF.qp)) {
        double vka_ts_tick_ns(void);
        OF.ts_tick = vka_ts_tick_ns();
        if (!(OF.ts_tick > 0)) OF.ts_tick = V.props.limits.timestampPeriod;
        OF.ts_ok = 1;
    }

    OF.state = 1;
    VLOG("optflow_fg: self-contained UBWC Vulkan 2x optical-flow pipelines ready (zero DLL, subgroup-free)");
    return 1;
}

static void of_teardown(void) {
    if (!OF.built) return;
    vka_queue_idle();
    for (int k = 0; k < NOF; k++) {
        if (OF.fr[k].held) { vka_tex_drop(OF.fr[k].held); OF.fr[k].held = NULL; }
        OF.fr[k].timed = 0;
        OF.fr[k].probed = 0;
        if (OF.out_view[k]) { vk.vkDestroyImageView(V.dev, OF.out_view[k], NULL); OF.out_view[k] = VK_NULL_HANDLE; }
        if (OF.out[k]) { vka_tex_drop(OF.out[k]); OF.out[k] = NULL; }
    }
    if (OF.probe_map) { vk.vkUnmapMemory(V.dev, OF.probe_mem); OF.probe_map = NULL; }
    if (OF.probe_buf) { vk.vkDestroyBuffer(V.dev, OF.probe_buf, NULL); OF.probe_buf = VK_NULL_HANDLE; }
    if (OF.probe_mem) { vk.vkFreeMemory(V.dev, OF.probe_mem, NULL); OF.probe_mem = VK_NULL_HANDLE; }
    free(OF.probe_prev); OF.probe_prev = NULL;
    OF.probe_w = OF.probe_h = OF.probe_stride = 0;
    OF.probe_have_prev = OF.still_streak = 0; OF.still_skipped = 0;
    for (int i = 0; i < 2; i++) {
        of_tex_free(&OF.in[i]);
        for (int l = 0; l < OF_LVLS; l++) of_tex_free(&OF.luma[i][l]);
    }
    for (int l = 0; l < OF_LVLS; l++) of_tex_free(&OF.flow[l]);
    of_tex_free(&OF.flow_sm);
    OF.built = 0; OF.count = 0; OF.last_t = 0; OF.ema_int = 0; OF.out_period = 0; OF.longer_since = 0;
    OF.ts_n = 0; OF.ts_sum = 0; OF.ts_max = 0;
}

static int of_build(VkExtent2D e) {
    of_teardown();
    uint32_t w = e.width < 64 ? 64 : e.width, h = e.height < 64 ? 64 : e.height;
    VkImageUsageFlags u_in = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
    VkImageUsageFlags u_rt = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
    uint32_t fl0_w = (w + 3) >> 2, fl0_h = (h + 3) >> 2;
    if (fl0_w > 320) { fl0_h = (uint32_t)((uint64_t)fl0_h * 320 / fl0_w); fl0_w = 320; }
    if (fl0_h > 180) { fl0_w = (uint32_t)((uint64_t)fl0_w * 180 / fl0_h); fl0_h = 180; }
    if (fl0_w < 32) fl0_w = 32;
    if (fl0_h < 18) fl0_h = 18;
    for (int i = 0; i < 2; i++) {
        if (!of_tex_new(&OF.in[i], w, h, VK_FORMAT_R8G8B8A8_UNORM, u_in)) { of_teardown(); return 0; }
        uint32_t lw = fl0_w, lh = fl0_h;
        for (int l = 0; l < OF_LVLS; l++) {
            VkImageUsageFlags lu = (l == OF_LVLS - 1) ? (u_rt | VK_IMAGE_USAGE_TRANSFER_SRC_BIT) : u_rt;
            if (!of_tex_new(&OF.luma[i][l], lw, lh, VK_FORMAT_R8G8B8A8_UNORM, lu)) { of_teardown(); return 0; }
            lw = (lw + 1) >> 1; lh = (lh + 1) >> 1;
        }
    }
    // Allocate tiny host-visible ring buffer (3 x ~3.7 KB) for zero-stall still-scene detection
    OF.probe_w = OF.luma[0][OF_LVLS - 1].w;
    OF.probe_h = OF.luma[0][OF_LVLS - 1].h;
    OF.probe_stride = OF.probe_w * OF.probe_h * 4u;
    {
        VkBufferCreateInfo bci = {VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO, .size = (VkDeviceSize)NOF * OF.probe_stride, .usage = VK_BUFFER_USAGE_TRANSFER_DST_BIT};
        VkMemoryRequirements mr = {0};
        if (OF.probe_stride && !vk.vkCreateBuffer(V.dev, &bci, NULL, &OF.probe_buf)) {
            vk.vkGetBufferMemoryRequirements(V.dev, OF.probe_buf, &mr);
            uint32_t mt = vka_mem_type(mr.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT, 0);
            VkMemoryAllocateInfo mai = {VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, .allocationSize = mr.size, .memoryTypeIndex = mt};
            void *p = NULL;
            if (mt != UINT32_MAX && !vk.vkAllocateMemory(V.dev, &mai, NULL, &OF.probe_mem)
                && !vk.vkBindBufferMemory(V.dev, OF.probe_buf, OF.probe_mem, 0)
                && !vk.vkMapMemory(V.dev, OF.probe_mem, 0, VK_WHOLE_SIZE, 0, &p)) {
                OF.probe_map = (uint8_t *)p;
                OF.probe_prev = calloc(1, OF.probe_stride);
            } else {
                if (OF.probe_buf) { vk.vkDestroyBuffer(V.dev, OF.probe_buf, NULL); OF.probe_buf = VK_NULL_HANDLE; }
                if (OF.probe_mem) { vk.vkFreeMemory(V.dev, OF.probe_mem, NULL); OF.probe_mem = VK_NULL_HANDLE; }
            }
        }
    }
    uint32_t fw = fl0_w, fh = fl0_h;
    for (int l = 0; l < OF_LVLS; l++) {
        if (!of_tex_new(&OF.flow[l], fw, fh, VK_FORMAT_R16G16B16A16_SFLOAT, u_rt)) { of_teardown(); return 0; }
        fw = (fw + 1) >> 1; fh = (fh + 1) >> 1;
    }
    if (!of_tex_new(&OF.flow_sm, OF.flow[0].w, OF.flow[0].h, VK_FORMAT_R16G16B16A16_SFLOAT, u_rt)) { of_teardown(); return 0; }
    for (int k = 0; k < NOF; k++) {
        if (!(OF.out[k] = of_out_new((VkExtent2D){w, h}, k, &OF.out_view[k]))) { of_teardown(); return 0; }
    }
    OF.ext = (VkExtent2D){w, h};
    OF.built = 1;
    VLOG("optflow_fg: chain ready %ux%u (flow %ux%u -> %ux%u, 3-slot UBWC output ring)",
         w, h, OF.flow[0].w, OF.flow[0].h, OF.flow[OF_LVLS - 1].w, OF.flow[OF_LVLS - 1].h);
    return 1;
}

static void of_bind3(VkDescriptorSet set, VkImageView v0, VkImageLayout l0, VkImageView v1, VkImageLayout l1, VkImageView v2, VkImageLayout l2) {
    VkDescriptorImageInfo ii[3] = {
        {OF.lin_smp, v0, l0},
        {OF.lin_smp, v1 ? v1 : v0, v1 ? l1 : l0},
        {OF.lin_smp, v2 ? v2 : v0, v2 ? l2 : l0},
    };
    VkWriteDescriptorSet wr[3] = {
        {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, .dstSet = set, .dstBinding = 0, .descriptorCount = 1, .descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, .pImageInfo = &ii[0]},
        {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, .dstSet = set, .dstBinding = 1, .descriptorCount = 1, .descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, .pImageInfo = &ii[1]},
        {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, .dstSet = set, .dstBinding = 2, .descriptorCount = 1, .descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, .pImageInfo = &ii[2]},
    };
    vk.vkUpdateDescriptorSets(V.dev, 3, wr, 0, NULL);
}

static void of_draw_pass(VkCommandBuffer cb, VkPipeline pipe, VkDescriptorSet set, VkImage dst_img, VkImageView dst_view,
                         uint32_t dw, uint32_t dh, VkImageLayout final_layout, const void *pc, uint32_t pc_size) {
    vka_img_barrier(cb, dst_img, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
    VkRect2D sc = {{0, 0}, {dw, dh}};
    VkViewport vp = {0.0f, 0.0f, (float)dw, (float)dh, 0.0f, 1.0f};
    VkRenderingAttachmentInfo ca = {
        VK_STRUCTURE_TYPE_RENDERING_ATTACHMENT_INFO, .imageView = dst_view,
        .imageLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
        .loadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE, .storeOp = VK_ATTACHMENT_STORE_OP_STORE,
    };
    VkRenderingInfo ri = {VK_STRUCTURE_TYPE_RENDERING_INFO, .renderArea = sc, .layerCount = 1, .colorAttachmentCount = 1, .pColorAttachments = &ca};
    vk.vkCmdBeginRendering(cb, &ri);
    vk.vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, pipe);
    vk.vkCmdBindDescriptorSets(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, OF.lay, 0, 1, &set, 0, NULL);
    vk.vkCmdPushConstants(cb, OF.lay, VK_SHADER_STAGE_FRAGMENT_BIT, 0, pc_size, pc);
    vk.vkCmdSetViewport(cb, 0, 1, &vp);
    vk.vkCmdSetScissor(cb, 0, 1, &sc);
    vk.vkCmdDraw(cb, 3, 1, 0, 0);
    vk.vkCmdEndRendering(cb);
    vka_img_barrier(cb, dst_img, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, final_layout);
}

static void of_ts_take(unsigned k) {
    if (!OF.ts_ok || !OF.fr[k].timed) return;
    OF.fr[k].timed = 0;
    uint64_t t[2];
    if (OF.ts_get(V.dev, OF.qp, 2 * k, 2, sizeof t, t, 8, VK_QUERY_RESULT_64_BIT) || t[1] <= t[0]) return;
    double ms = (double)(t[1] - t[0]) * OF.ts_tick / 1e6;
    OF.ts_n++;
    OF.ts_sum += ms;
    if (ms > OF.ts_max) OF.ts_max = ms;
    if (OF.ts_n >= 120) {
        double base_fps = OF.ema_int > 1e-4 ? 1.0 / OF.ema_int : 0.0;
        VLOG("optflow_fg: GPU %.2f ms avg (%.2f ms max), 2x (1 gen/frame, %u still skipped), %ux%u flow %ux%u, base %.1f -> out %.1f fps",
             OF.ts_sum / (double)OF.ts_n, OF.ts_max, OF.still_skipped, OF.ext.width, OF.ext.height, OF.flow[0].w, OF.flow[0].h, base_fps, base_fps * 2.0);
        OF.ts_n = 0; OF.ts_sum = 0.0; OF.ts_max = 0.0; OF.still_skipped = 0;
    }
}

int vka_of_frame(uint64_t serial, const int *crop, double period, uint64_t fence, int format, vka_img **gen, double *hold, double *out_period) {
    (void)format;
    *hold = 0.0;
    *out_period = 0.0;
    if (vka_hung()) return 0;

    int on = VKA_ENV("DM_VK_FRAME_GEN", 0) != 0;
    if (!on) {
        if (OF.built) { of_teardown(); vka_fps_fg(0, 1); VLOG("optflow_fg: off"); }
        return 0;
    }
    if (!of_init_once()) return 0;

    // Respect Elden Ring's active base FPS cap (30 / 40 / 60) for clean 2x display-timing pacing (30->60, 40->80, 60->120)
    int dm_fps_cap_get(void) __attribute__((weak)), nxhost_fps_limit_get(void) __attribute__((weak));
    {
        int lim = (&dm_fps_cap_get) ? dm_fps_cap_get() : 0;
        if (lim <= 0 && &nxhost_fps_limit_get) lim = nxhost_fps_limit_get();
        if (lim > 0 && period < 1.0 / (double)lim) period = 1.0 / (double)lim;
    }

    double tnow = of_mono_s();
    if (OF.last_t > 0.0) {
        double dt = tnow - OF.last_t;
        if (dt >= 0.005 && dt <= 0.250) {
            OF.ema_int = OF.ema_int > 0.0 ? OF.ema_int + (dt - OF.ema_int) * 0.15 : dt;
        }
    }
    OF.last_t = tnow;

    double want = period > 0.0 ? period * 0.5 : (1.0 / 120.0);
    if (OF.out_period <= 0.0 || want < OF.out_period - 1e-4) { OF.out_period = want; OF.longer_since = 0.0; }
    else if (want > OF.out_period + 1e-4) {
        if (OF.longer_since <= 0.0) OF.longer_since = tnow;
        else if (tnow - OF.longer_since >= 2.0) { OF.out_period = want; OF.longer_since = 0.0; }
    } else OF.longer_since = 0.0;
    *out_period = OF.out_period;

    vka_img *im = vka_tex_acquire(serial);
    if (!im) return 0;
    int cx = 0, cy = 0, cw = (int)im->w, ch = (int)im->h;
    if (crop && crop[2] > 0 && crop[3] > 0) { cx = crop[0]; cy = crop[1]; cw = crop[2]; ch = crop[3]; }
    VkFormatProperties fp = {0};
    vk.vkGetPhysicalDeviceFormatProperties(V.pd, im->f.vk, &fp);
    if (!im->inited || im->aspect != VK_IMAGE_ASPECT_COLOR_BIT || im->f.kind || im->samples != 1
        || !(fp.optimalTilingFeatures & VK_FORMAT_FEATURE_BLIT_SRC_BIT) || cw <= 0 || ch <= 0) {
        vka_tex_drop(im);
        return 0;
    }

    // Keep full native game crop resolution (up to 1920x1080) even in Eco Mode so every generated frame stays
    // razor-sharp at native 1080p (only ~0.15 W extra vs 720p). Opt-in 720p FG buffer via DM_VK_FRAME_GEN_720P=1.
    uint32_t max_w = 1920u, max_h = 1080u;
    if (VKA_ENV("DM_VK_FRAME_GEN_720P", 0)) { max_w = 1280u; max_h = 720u; }
    uint32_t ew = (uint32_t)cw, eh = (uint32_t)ch;
    if (ew > max_w) { eh = (uint32_t)((uint64_t)eh * max_w / ew); ew = max_w; }
    if (eh > max_h) { ew = (uint32_t)((uint64_t)ew * max_h / eh); eh = max_h; }
    ew = (ew + 3u) & ~3u; eh = (eh + 3u) & ~3u;
    if (!OF.built || OF.ext.width != ew || OF.ext.height != eh) {
        if (!of_build((VkExtent2D){ew, eh})) { vka_tex_drop(im); return 0; }
    }

    unsigned k = OF.fi++ % NOF;
    if (!OF.fr[k].cb) {
        if (!OF.cpool) {
            VkCommandPoolCreateInfo pi = {VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO, .flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT, .queueFamilyIndex = V.qf};
            vk.vkCreateCommandPool(V.dev, &pi, NULL, &OF.cpool);
        }
        VkCommandBufferAllocateInfo ai = {VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO, .commandPool = OF.cpool, .level = VK_COMMAND_BUFFER_LEVEL_PRIMARY, .commandBufferCount = 1};
        VkFenceCreateInfo fci = {VK_STRUCTURE_TYPE_FENCE_CREATE_INFO, .flags = VK_FENCE_CREATE_SIGNALED_BIT};
        vk.vkAllocateCommandBuffers(V.dev, &ai, &OF.fr[k].cb);
        vk.vkCreateFence(V.dev, &fci, NULL, &OF.fr[k].fence);
    }
    for (VkResult w; !vka_hung() && (w = vk.vkWaitForFences(V.dev, 1, &OF.fr[k].fence, VK_TRUE, 100000000ull)) == VK_TIMEOUT;) {}
    if (vka_hung()) { vka_tex_drop(im); return 0; }
    of_ts_take(k);
    if (OF.fr[k].held) { vka_tex_drop(OF.fr[k].held); OF.fr[k].held = NULL; }
    if (OF.probe_map && OF.probe_prev && OF.fr[k].probed) {
        OF.fr[k].probed = 0;
        const uint8_t *cp = OF.probe_map + (size_t)k * OF.probe_stride;
        if (OF.probe_have_prev) {
            uint64_t diff = 0;
            int max_d = 0;
            for (uint32_t i = 0; i < OF.probe_stride; i++) {
                int d = (int)cp[i] - (int)OF.probe_prev[i];
                if (d < 0) d = -d;
                diff += (uint64_t)d;
                if (d > max_d) max_d = d;
            }
            // Strict still-scene check: mean delta < 0.20/255 AND peak pixel delta < 5/255
            // so dark walking/combat scenes NEVER false-trigger while paused/static menus sleep cleanly.
            if (max_d < 5 && diff * 5ull < (uint64_t)OF.probe_stride) {
                if (OF.still_streak < 30) OF.still_streak++;
            } else {
                OF.still_streak = 0;
            }
        }
        memcpy(OF.probe_prev, cp, OF.probe_stride);
        OF.probe_have_prev = 1;
    }

    uint64_t count = OF.count++;
    int cur = (int)(count & 1u), prev = 1 - cur;
    int can_gen = count >= 1;

    // Host Side Panel bypass: pause midpoint synthesis only while the Android Side Panel holds focus
    // (in-game menus including Equipment, Inventory, and Sites of Grace are handled pixel-accurately by
    // of_interp.frag's wide-neighborhood still-scene UI-jump guard with zero 60->30 Hz cadence blip).
    static int s_prev_panel = 0;
    int panel_bypass = 0;
    {
        dm_warp_input wi;
        dm_warp_input_snapshot(&wi);
        if (VKA_ENV("DM_VK_FRAME_GEN_MENU_BYPASS", 1)) panel_bypass = wi.bypass_panel;
        // Wake immediately from still-scene sleep the instant the player touches the camera stick
        if (fabsf(wi.rx) > 0.12f || fabsf(wi.ry) > 0.12f) OF.still_streak = 0;
    }
    int skip_panel_edge = panel_bypass || s_prev_panel;
    s_prev_panel = panel_bypass;
    if (skip_panel_edge) {
        can_gen = 0;
        *out_period = 0.0;
        vka_fps_fg(0, 1);
    }
    if (can_gen && VKA_ENV("DM_VK_FRAME_GEN_STILL", 1) && OF.still_streak >= 15) {
        can_gen = 0;
        OF.still_skipped++;
    }

    // Refresh-rate guard: only emit generated frame if panel has room (>= 1.65 refreshes per game frame,
    // allowing reliable 30->60 fps on a 60 Hz panel even with slight frame-time jitter).
    uint64_t rns = VKA_ENV("DM_VK_FG_REFRESH_CAP", 1) ? vka_refresh_ns() : 0;
    double gp = OF.ema_int > period ? OF.ema_int : period;
    if (can_gen && rns && gp > 0.0 && (gp * 1e9 / (double)rns) < 1.65) can_gen = 0;

    vk.vkResetFences(V.dev, 1, &OF.fr[k].fence);
    VkCommandBuffer cb = OF.fr[k].cb;
    vk.vkResetCommandBuffer(cb, 0);
    VkCommandBufferBeginInfo bi = {VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO, .flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT};
    vk.vkBeginCommandBuffer(cb, &bi);

    int timed = can_gen && OF.ts_ok;
    if (timed) OF.ts_reset(cb, OF.qp, 2 * k, 2);
    vka_barrier(cb); // wait for game frame writes to window texture
    if (timed) OF.ts_write(cb, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, OF.qp, 2 * k);

    // 1. Copy game frame crop -> OF.in[cur] (preserving origin orientation for present_one)
    vka_img_barrier(cb, OF.in[cur].img, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
    VkImageBlit bl = {
        {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1}, {{cx, cy, 0}, {cx + cw, cy + ch, 1}},
        {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1}, {{0, 0, 0}, {(int32_t)OF.ext.width, (int32_t)OF.ext.height, 1}},
    };
    vk.vkCmdBlitImage(cb, im->img, VK_IMAGE_LAYOUT_GENERAL, OF.in[cur].img, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &bl,
                      (fp.optimalTilingFeatures & VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT) ? VK_FILTER_LINEAR : VK_FILTER_NEAREST);
    vka_img_barrier(cb, OF.in[cur].img, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);

    // 2. Build 4-level R16F luma pyramid for current frame
    int si_idx = 0;
    {
        float pc[4] = {1.0f / (float)OF.luma[cur][0].w, 1.0f / (float)OF.luma[cur][0].h, 1.0f / (float)OF.ext.width, 1.0f / (float)OF.ext.height};
        of_bind3(OF.set[k][si_idx], OF.in[cur].view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK_NULL_HANDLE, VK_IMAGE_LAYOUT_UNDEFINED, VK_NULL_HANDLE, VK_IMAGE_LAYOUT_UNDEFINED);
        of_draw_pass(cb, OF.p_luma, OF.set[k][si_idx++], OF.luma[cur][0].img, OF.luma[cur][0].view, OF.luma[cur][0].w, OF.luma[cur][0].h, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, pc, sizeof pc);
    }
    for (int l = 1; l < OF_LVLS; l++) {
        float pc[4] = {1.0f / (float)OF.luma[cur][l].w, 1.0f / (float)OF.luma[cur][l].h, 1.0f / (float)OF.luma[cur][l - 1].w, 1.0f / (float)OF.luma[cur][l - 1].h};
        of_bind3(OF.set[k][si_idx], OF.luma[cur][l - 1].view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK_NULL_HANDLE, VK_IMAGE_LAYOUT_UNDEFINED, VK_NULL_HANDLE, VK_IMAGE_LAYOUT_UNDEFINED);
        of_draw_pass(cb, OF.p_down, OF.set[k][si_idx++], OF.luma[cur][l].img, OF.luma[cur][l].view, OF.luma[cur][l].w, OF.luma[cur][l].h, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, pc, sizeof pc);
    }
    if (OF.probe_buf && OF.probe_map) {
        of_tex *pt = &OF.luma[cur][OF_LVLS - 1];
        vka_img_barrier(cb, pt->img, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
        VkBufferImageCopy bic = {
            .bufferOffset = (VkDeviceSize)k * OF.probe_stride,
            .imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1},
            .imageExtent = {pt->w, pt->h, 1},
        };
        vk.vkCmdCopyImageToBuffer(cb, pt->img, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, OF.probe_buf, 1, &bic);
        vka_img_barrier(cb, pt->img, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        OF.fr[k].probed = 1;
    }

    if (can_gen) {
        // 3. Coarse-to-fine winner-take-all RGB+Luma midpoint optical flow (Level 3 -> Level 0)
        // rad=4 at Level 3 (40x23) + max_mv=0.12 UV covers fast camera pans even at 30 FPS (1080p)!
        for (int l = OF_LVLS - 1; l >= 0; l--) {
            int has_coarse = (l < OF_LVLS - 1);
            float rad = (l == OF_LVLS - 1) ? 4.0f : (l == OF_LVLS - 2 ? 2.0f : 1.0f);
            float pc[8] = {
                1.0f / (float)OF.flow[l].w, 1.0f / (float)OF.flow[l].h, has_coarse ? 1.0f : 0.0f, rad,
                0.12f, 0.12f, 0.0f, 0.0f,
            };
            of_bind3(OF.set[k][si_idx],
                     OF.luma[prev][l].view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                     OF.luma[cur][l].view,  VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                     has_coarse ? OF.flow[l + 1].view : OF.luma[cur][l].view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            of_draw_pass(cb, OF.p_flow, OF.set[k][si_idx++], OF.flow[l].img, OF.flow[l].view, OF.flow[l].w, OF.flow[l].h, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, pc, sizeof pc);
        }

        // 4. Edge-preserving bilateral flow smoothing at Level 0 (320x180)
        {
            float pc[4] = {1.0f / (float)OF.flow_sm.w, 1.0f / (float)OF.flow_sm.h, 0.0f, 0.0f};
            of_bind3(OF.set[k][si_idx],
                     OF.flow[0].view,      VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                     OF.luma[cur][0].view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                     VK_NULL_HANDLE,       VK_IMAGE_LAYOUT_UNDEFINED);
            of_draw_pass(cb, OF.p_smooth, OF.set[k][si_idx++], OF.flow_sm.img, OF.flow_sm.view, OF.flow_sm.w, OF.flow_sm.h, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, pc, sizeof pc);
        }

        // 5. Occlusion-aware & HUD-protected midpoint frame synthesis -> OF.out[k] (GENERAL for present_one)
        {
            float pc[8] = {
                1.0f / (float)OF.ext.width, 1.0f / (float)OF.ext.height,
                vka_origin_ll() ? 1.0f : 0.0f,
                VKA_ENV("DM_VK_FRAME_GEN_HUD_MASK", 1) ? 1.0f : 0.0f,
                0.5f, (float)VKA_ENVF("DM_VK_FRAME_GEN_DISOCC", 0.09),
                (float)VKA_ENV("DM_VK_FRAME_GEN_DEBUG", 0), 0.0f,
            };
            of_bind3(OF.set[k][si_idx],
                     OF.in[prev].view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                     OF.in[cur].view,  VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                     OF.flow_sm.view,  VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            of_draw_pass(cb, OF.p_interp, OF.set[k][si_idx++], OF.out[k]->img, OF.out_view[k], OF.ext.width, OF.ext.height, VK_IMAGE_LAYOUT_GENERAL, pc, sizeof pc);
        }
    }

    if (timed) OF.ts_write(cb, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, OF.qp, 2 * k + 1);
    OF.fr[k].timed = timed;
    vka_barrier(cb);
    vk.vkEndCommandBuffer(cb);

    // GPU-side timeline wait (NO CPU vka_tl_wait stall!) + Turnip gate drain before submitting on V.q
    VkPipelineStageFlags st = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
    uint64_t wait_v = fence;
    VkTimelineSemaphoreSubmitInfo ti = {VK_STRUCTURE_TYPE_TIMELINE_SEMAPHORE_SUBMIT_INFO, .waitSemaphoreValueCount = 1, .pWaitSemaphoreValues = &wait_v};
    VkSubmitInfo si = {
        VK_STRUCTURE_TYPE_SUBMIT_INFO, .pNext = &ti,
        .waitSemaphoreCount = wait_v ? 1 : 0, .pWaitSemaphores = &V.tl, .pWaitDstStageMask = &st,
        .commandBufferCount = 1, .pCommandBuffers = &cb,
    };
    uint64_t gw_ns = (uint64_t)(VKA_ENVF("DM_VK_PRESENT_GATE_WAIT", V.driver_id == VK_DRIVER_ID_MESA_TURNIP ? 30.0 : 0.0) * 1e6), gw_t0 = now_ns();
    for (;;) {
        pthread_mutex_lock(&V.qmu);
        if (vka_hung() || !vka_gate_pending() || !gw_ns || now_ns() - gw_t0 >= gw_ns) break;
        pthread_mutex_unlock(&V.qmu);
        vka_gate_drain(gw_ns - (now_ns() - gw_t0));
    }
    if (wait_v > V.tl_queued) wait_v = V.tl_queued;
    VkResult r = vka_hung() ? VK_ERROR_DEVICE_LOST : vk.vkQueueSubmit(V.q, 1, &si, OF.fr[k].fence);
    pthread_mutex_unlock(&V.qmu);
    OF.fr[k].held = im;
    if (r == VK_ERROR_DEVICE_LOST) vka_device_lost("optflow_fg submission");
    if (r) {
        vk.vkDestroyFence(V.dev, OF.fr[k].fence, NULL);
        VkFenceCreateInfo fci = {VK_STRUCTURE_TYPE_FENCE_CREATE_INFO, .flags = VK_FENCE_CREATE_SIGNALED_BIT};
        vk.vkCreateFence(V.dev, &fci, NULL, &OF.fr[k].fence);
        OF.fr[k].timed = 0;
        VRED_ONCE("optflow_fg: submit failed (%d)", r);
        return 0;
    }

    if (!can_gen) return 0;
    gen[0] = OF.out[k];
    // Never round hold UP past half the game interval (which backpressures the FIFO swapchain, drops base FPS,
    // and piles up 3-4 frames of display latency!). Pace tightly at <= half the real game interval.
    double interval = OF.ema_int > 0.0 ? OF.ema_int : period;
    if (period > 0.0 && interval < period) interval = period;
    if (interval <= 0.0) interval = 1.0 / 40.0;
    *hold = interval * 0.48;
    if (rns) {
        double nr = (*hold * 1e9) / (double)rns, w = floor(nr);
        if (w >= 1.0 && (nr - w) <= 0.25) *hold = w * (double)rns / 1e9;
    }
    vka_fps_fg(1, 2);
    return 1;
}
#endif
#endif
