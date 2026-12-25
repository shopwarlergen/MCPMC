package com.mcpmc.mixin;

import net.minecraft.client.Mouse;
import net.minecraft.client.input.MouseInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Mouse.class)
public interface MouseInvoker {
    @Invoker("onCursorPos")
    void mcpmc$onCursorPos(long window, double x, double y);

    @Invoker("onMouseButton")
    void mcpmc$onMouseButton(long window, MouseInput input, int action);

    @Invoker("onMouseScroll")
    void mcpmc$onMouseScroll(long window, double horizontal, double vertical);
}
