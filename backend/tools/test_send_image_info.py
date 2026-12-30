#!/usr/bin/env python3
"""
向 Spring Boot 发送 image_info 测试消息。

HTTP（推荐，无第三方依赖）:
    python test_send_image_info.py

WebSocket（需要安装 websocket-client）:
    pip install websocket-client
    python test_send_image_info.py --transport websocket
"""

import argparse
import json
import sys
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen


MESSAGE = {
    "type": "image_info",
    "time": "2026-06-15 08:30:00.123",
    "satelliteid": "Xw01",
    "data": {
        "png": "/home/xw/SAVE/new/20260615_083500/exr/20260615_163754_frame01.png",
        "exr": "/home/xw/SAVE/new/20260615_083500/exr/20260615_163754_frame01.exr",
        "ply": "/home/xw/SAVE/new/20260615_083500/exr/20260615_163754_frame01.ply",
    },
}


def send_http(base_url: str) -> None:
    """通过 REST API 发送并打印后端响应。"""
    url = f"{base_url.rstrip('/')}/api/image-info"
    body = json.dumps(MESSAGE, ensure_ascii=False).encode("utf-8")
    request = Request(
        url,
        data=body,
        method="POST",
        headers={"Content-Type": "application/json; charset=utf-8"},
    )

    try:
        with urlopen(request, timeout=10) as response:
            result = response.read().decode("utf-8")
            print(f"HTTP {response.status}")
            print(json.dumps(json.loads(result), ensure_ascii=False, indent=2))
    except HTTPError as error:
        print(f"HTTP {error.code}")
        print(error.read().decode("utf-8", errors="replace"))
        sys.exit(1)
    except URLError as error:
        print(f"连接失败: {error.reason}")
        print("请确认 Spring Boot 已启动，并监听 http://localhost:8080")
        sys.exit(1)


def send_websocket(ws_url: str) -> None:
    """通过现有遥测 WebSocket 发送并等待入库确认。"""
    try:
        import websocket
    except ImportError:
        print("缺少依赖，请先执行: pip install websocket-client")
        sys.exit(1)

    ws = websocket.create_connection(ws_url, timeout=10)
    try:
        ws.send(json.dumps(MESSAGE, ensure_ascii=False))
        print("发送成功，等待后端确认...")
        print(ws.recv())
    finally:
        ws.close()


def main() -> None:
    """解析命令行参数并选择发送方式。"""
    parser = argparse.ArgumentParser(description="发送卫星 image_info 测试消息")
    parser.add_argument(
        "--transport",
        choices=("http", "websocket"),
        default="http",
        help="发送方式，默认 http",
    )
    parser.add_argument(
        "--base-url",
        default="http://localhost:8080",
        help="Spring Boot HTTP 地址",
    )
    parser.add_argument(
        "--ws-url",
        default="ws://localhost:8080/ws/telemetry",
        help="Spring Boot WebSocket 地址",
    )
    args = parser.parse_args()

    print("发送内容:")
    print(json.dumps(MESSAGE, ensure_ascii=False, indent=2))

    if args.transport == "websocket":
        send_websocket(args.ws_url)
    else:
        send_http(args.base_url)


if __name__ == "__main__":
    main()
