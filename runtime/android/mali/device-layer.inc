// SPDX-License-Identifier: GPL-3.0-or-later
// Modified for Elden Native: Android loader adapter, December 2026.
// Android checks these two property lists before it has a physical device.
// Export the same metadata for both lists so the device gets a layer link.
extern "C" VKB_LAYER_EXPORT VKAPI_ATTR VkResult VKAPI_CALL
vkEnumerateDeviceLayerProperties(VkPhysicalDevice, uint32_t *count, VkLayerProperties *properties) {
    return Layer_vkEnumerateInstanceLayerProperties(count, properties);
}
