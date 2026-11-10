"""把一段 bpy 脚本通过 Blender Lab 官方 MCP 送进正在运行的 Blender 执行。

为什么要有这个：
Cursor 里的 MCP 工具要等用户在设置里点「启用」才可用；但调试脚本时又需要一个
不依赖 UI 的复现入口。这个脚本就是那条旁路 —— 与 Cursor 里调用的是同一个
MCP server、同一个插件 socket，只是入口换成命令行。

用法：
    uv run --directory E:\\blender_mcp\\mcp python tools/tripo3d/mcp_run.py <脚本.py>

脚本约定：
    把想返回的数据赋给名为 `result` 的变量（可为 dict / list / 基本类型）。
    只有 `result` 会被回传，stdout 打印的内容也会被捕获一并返回。

退出码：
    0  执行成功
    1  MCP 或 Blender 端报错（错误原文打到 stderr）
"""

from __future__ import annotations

import asyncio
import json
import sys
from pathlib import Path

from mcp import ClientSession, StdioServerParameters
from mcp.client.stdio import stdio_client

UV_EXE = r"C:\Users\MSI1\AppData\Local\Programs\Python\Python312\Scripts\uv.exe"
SERVER_DIR = r"E:\blender_mcp\mcp"


async def run_code(code: str) -> int:
    params = StdioServerParameters(command=UV_EXE, args=["--directory", SERVER_DIR, "run", "blender-mcp"])
    async with stdio_client(params) as (read_stream, write_stream):
        async with ClientSession(read_stream, write_stream) as session:
            await session.initialize()
            reply = await session.call_tool("execute_blender_code", {"code": code})
            text = "".join(b.text for b in reply.content if getattr(b, "type", "") == "text")
            print(text)
            return 1 if reply.isError else 0


def main() -> int:
    if len(sys.argv) < 2:
        print("用法: mcp_run.py <脚本.py>", file=sys.stderr)
        return 1
    script_path = Path(sys.argv[1])
    if not script_path.is_file():
        print(f"找不到脚本：{script_path}", file=sys.stderr)
        return 1
    print(json.dumps({"running": str(script_path)}, ensure_ascii=False))
    return asyncio.run(run_code(script_path.read_text(encoding="utf-8")))


if __name__ == "__main__":
    sys.exit(main())
