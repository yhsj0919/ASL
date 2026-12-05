import ctypes as c

class InstanceInfo(c.Structure):
    _fields_ = [
        ("type", c.c_uint32), ("next", c.c_void_p), ("flags", c.c_uint32),
        ("application", c.c_void_p), ("layer_count", c.c_uint32), ("layers", c.c_void_p),
        ("extension_count", c.c_uint32), ("extensions", c.c_void_p),
    ]

vk = c.CDLL("libvulkan.so.1")
vk.vkCreateInstance.argtypes = (c.POINTER(InstanceInfo), c.c_void_p, c.POINTER(c.c_void_p))
vk.vkEnumeratePhysicalDevices.argtypes = (c.c_void_p, c.POINTER(c.c_uint32), c.POINTER(c.c_void_p))
vk.vkGetPhysicalDeviceProperties.argtypes = (c.c_void_p, c.c_void_p)
vk.vkDestroyInstance.argtypes = (c.c_void_p, c.c_void_p)
vk.vkDestroyInstance.restype = None
instance = c.c_void_p()
if vk.vkCreateInstance(c.byref(InstanceInfo(type=1)), None, c.byref(instance)):
    raise SystemExit(1)
try:
    count = c.c_uint32()
    if vk.vkEnumeratePhysicalDevices(instance, c.byref(count), None) or not count.value:
        raise SystemExit(1)
    devices = (c.c_void_p * count.value)()
    if vk.vkEnumeratePhysicalDevices(instance, c.byref(count), devices):
        raise SystemExit(1)
    for device in devices:
        properties = (c.c_uint64 * 128)()
        vk.vkGetPhysicalDeviceProperties(device, properties)
        raw = bytes(properties)
        if int.from_bytes(raw[16:20], "little") in (1, 2, 3):
            print(raw[20:276].split(b"\0", 1)[0].decode("utf-8", errors="replace"))
            break
    else:
        raise SystemExit(1)
finally:
    vk.vkDestroyInstance(instance, None)
