"""Blender Lab 官方 MCP 的连通性自检脚本。

为什么需要它：
Cursor 是否加载 `.cursor/mcp.json` 取决于用户在设置里点「启用」，我无法代点。
所以在把链路交给 Cursor 之前，先用 MCP 官方的 Python 客户端直接走 stdio 连一遍，
证明「MCP 服务器 → 插件 socket → Blender」三段都通，避免把「配置错了」和
「没点启用」混为一谈。

用法（在 MCP 服务器目录下，用它的 venv）：
    uv run --directory E:\\blender_mcp\\mcp python E:\\SpaceTraveler\\tools\\tripo3d\\mcp_smoke_test.py

退出码：
    0  全部通过
    1  任一步失败（失败原因打到 stderr）
"""

from __future__ import annotations

import asyncio
import json
import sys

from mcp import ClientSession, StdioServerParameters
from mcp.client.stdio import stdio_client

# 与 .cursor/mcp.json 保持一致的启动方式：uv 在仓库目录里跑 blender-mcp
UV_EXE = r"C:\Users\MSI1\AppData\Local\Programs\Python\Python312\Scripts\uv.exe"
SERVER_DIR = r"E:\blender_mcp\mcp"

# 返回给调用方的探针代码：只读，不改场景，便于反复跑
PROBE_CODE = """
import bpy
result = {
    "blender": bpy.app.version_string,
    "objects": [
        {
            "name": obj.name,
            "type": obj.type,
            "verts": len(obj.data.vertices) if obj.type == "MESH" else None,
            "materials": [m.name for m in obj.data.materials] if obj.type == "MESH" else None,
        }
        for obj in bpy.context.scene.objects
    ],
}
"""


async def main() -> int:
    params = StdioServerParameters(
        command=UV_EXE,
        args=["--directory", SERVER_DIR, "run", "blender-mcp"],
    )
    async with stdio_client(params) as (read_stream, write_stream):
        async with ClientSession(read_stream, write_stream) as session:
            init = await session.initialize()
            print(f"[1] initialize OK  server={init.serverInfo.name} v={init.serverInfo.version}")

            listed = await session.list_tools()
            names = sorted(tool.name for tool in listed.tools)
            print(f"[2] list_tools OK  count={len(names)}")
            print("    " + ", ".join(names))

            reply = await session.call_tool("execute_blender_code", {"code": PROBE_CODE})
            text = "".join(block.text for block in reply.content if getattr(block, "type", "") == "text")
            print(f"[3] execute_blender_code OK  isError={reply.isError}")
            print("    " + text.replace("\n", " ")[:600])
            if reply.isError:
                return 1

            shot = await session.call_tool("get_screenshot_of_window_as_image", {})
            kinds = [getattr(block, "type", "?") for block in shot.content]
            print(f"[4] get_screenshot_of_window_as_image OK  blocks={kinds}")
            print(json.dumps({"probe_ok": True, "tool_count": len(names)}, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
