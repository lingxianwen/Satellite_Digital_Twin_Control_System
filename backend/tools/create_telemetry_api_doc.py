from docx import Document
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.enum.table import WD_TABLE_ALIGNMENT, WD_CELL_VERTICAL_ALIGNMENT
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Inches, Pt, RGBColor


OUTPUT = "docs/卫星遥测前端接口使用文档.docx"


def set_cell_shading(cell, fill):
    tc_pr = cell._tc.get_or_add_tcPr()
    shd = OxmlElement("w:shd")
    shd.set(qn("w:fill"), fill)
    tc_pr.append(shd)


def set_cell_width(cell, width):
    tc_pr = cell._tc.get_or_add_tcPr()
    tc_w = tc_pr.first_child_found_in("w:tcW")
    if tc_w is None:
        tc_w = OxmlElement("w:tcW")
        tc_pr.append(tc_w)
    tc_w.set(qn("w:w"), str(width))
    tc_w.set(qn("w:type"), "dxa")


def set_table_borders(table, color="D0D7DE"):
    tbl_pr = table._tbl.tblPr
    borders = tbl_pr.first_child_found_in("w:tblBorders")
    if borders is None:
        borders = OxmlElement("w:tblBorders")
        tbl_pr.append(borders)
    for edge in ("top", "left", "bottom", "right", "insideH", "insideV"):
        tag = "w:{}".format(edge)
        element = borders.find(qn(tag))
        if element is None:
            element = OxmlElement(tag)
            borders.append(element)
        element.set(qn("w:val"), "single")
        element.set(qn("w:sz"), "6")
        element.set(qn("w:space"), "0")
        element.set(qn("w:color"), color)


def add_table(document, headers, rows, widths):
    table = document.add_table(rows=1, cols=len(headers))
    table.alignment = WD_TABLE_ALIGNMENT.CENTER
    table.autofit = False
    set_table_borders(table)
    header_cells = table.rows[0].cells
    for index, text in enumerate(headers):
        cell = header_cells[index]
        cell.text = text
        cell.vertical_alignment = WD_CELL_VERTICAL_ALIGNMENT.CENTER
        set_cell_shading(cell, "E8EEF5")
        set_cell_width(cell, widths[index])
        for paragraph in cell.paragraphs:
            for run in paragraph.runs:
                run.font.bold = True
                run.font.size = Pt(9)
                run.font.name = "Microsoft YaHei"
    for row in rows:
        cells = table.add_row().cells
        for index, text in enumerate(row):
            cell = cells[index]
            cell.text = text
            cell.vertical_alignment = WD_CELL_VERTICAL_ALIGNMENT.CENTER
            set_cell_width(cell, widths[index])
            for paragraph in cell.paragraphs:
                paragraph.paragraph_format.space_after = Pt(2)
                for run in paragraph.runs:
                    run.font.size = Pt(9)
                    run.font.name = "Microsoft YaHei"
    document.add_paragraph()
    return table


def add_code_block(document, text):
    paragraph = document.add_paragraph()
    paragraph.paragraph_format.space_before = Pt(2)
    paragraph.paragraph_format.space_after = Pt(8)
    run = paragraph.add_run(text)
    run.font.name = "Consolas"
    run._element.rPr.rFonts.set(qn("w:eastAsia"), "Consolas")
    run.font.size = Pt(9)
    run.font.color.rgb = RGBColor(31, 41, 55)
    p_pr = paragraph._p.get_or_add_pPr()
    shd = OxmlElement("w:shd")
    shd.set(qn("w:fill"), "F6F8FA")
    p_pr.append(shd)


def add_note(document, title, text):
    paragraph = document.add_paragraph()
    paragraph.paragraph_format.space_before = Pt(4)
    paragraph.paragraph_format.space_after = Pt(8)
    run = paragraph.add_run("{}：".format(title))
    run.bold = True
    run.font.name = "Microsoft YaHei"
    run._element.rPr.rFonts.set(qn("w:eastAsia"), "Microsoft YaHei")
    run.font.color.rgb = RGBColor(31, 58, 95)
    run = paragraph.add_run(text)
    run.font.name = "Microsoft YaHei"
    run._element.rPr.rFonts.set(qn("w:eastAsia"), "Microsoft YaHei")
    p_pr = paragraph._p.get_or_add_pPr()
    shd = OxmlElement("w:shd")
    shd.set(qn("w:fill"), "F4F6F9")
    p_pr.append(shd)


def style_document(document):
    section = document.sections[0]
    section.top_margin = Inches(0.85)
    section.bottom_margin = Inches(0.85)
    section.left_margin = Inches(0.85)
    section.right_margin = Inches(0.85)

    styles = document.styles
    normal = styles["Normal"]
    normal.font.name = "Microsoft YaHei"
    normal._element.rPr.rFonts.set(qn("w:eastAsia"), "Microsoft YaHei")
    normal.font.size = Pt(10.5)
    normal.paragraph_format.line_spacing = 1.2
    normal.paragraph_format.space_after = Pt(6)

    for style_name, size, color in [
        ("Heading 1", 16, "1F4D78"),
        ("Heading 2", 13, "2E74B5"),
        ("Heading 3", 11.5, "1F4D78"),
    ]:
        style = styles[style_name]
        style.font.name = "Microsoft YaHei"
        style._element.rPr.rFonts.set(qn("w:eastAsia"), "Microsoft YaHei")
        style.font.size = Pt(size)
        style.font.color.rgb = RGBColor.from_string(color)
        style.font.bold = True
        style.paragraph_format.space_before = Pt(10)
        style.paragraph_format.space_after = Pt(4)


def build_document():
    document = Document()
    style_document(document)

    title = document.add_paragraph()
    title.alignment = WD_ALIGN_PARAGRAPH.CENTER
    title.paragraph_format.space_after = Pt(4)
    run = title.add_run("卫星遥测前端接口使用文档")
    run.font.name = "Microsoft YaHei"
    run._element.rPr.rFonts.set(qn("w:eastAsia"), "Microsoft YaHei")
    run.font.size = Pt(22)
    run.font.bold = True
    run.font.color.rgb = RGBColor(11, 37, 69)

    subtitle = document.add_paragraph()
    subtitle.alignment = WD_ALIGN_PARAGRAPH.CENTER
    subtitle.paragraph_format.space_after = Pt(14)
    run = subtitle.add_run("基于 satellite 与 information_connect 表的卫星/APID 动态关联")
    run.font.name = "Microsoft YaHei"
    run._element.rPr.rFonts.set(qn("w:eastAsia"), "Microsoft YaHei")
    run.font.size = Pt(11)
    run.font.color.rgb = RGBColor(75, 85, 99)

    add_note(
        document,
        "适用范围",
        "本文档说明 TelemetryMonitor 页面如何先访问后端数据库获取卫星列表，再根据 satellite 与 information_connect 的关系加载该卫星关联的 APID，并在实时/历史数据接收时按当前卫星和 APID 集合进行过滤显示。",
    )

    document.add_heading("1. 整体调用流程", level=1)
    steps = [
        "页面初始化时调用卫星元数据接口，获取所有卫星及其关联 APID。",
        "前端将 satelliteCode/bucket 作为卫星实时订阅和历史查询的 bucket 标识。",
        "用户选择某颗卫星后，SUBSYSTEMS 左侧菜单只展示 information_connect 中与该卫星关联的 APID。",
        "启动实时显示时，前端把当前卫星 bucket 提交给实时订阅接口，并连接 WebSocket。",
        "收到实时或历史数据后，前端先判断 Satellite 是否等于当前 bucket，再判断 _APID 是否属于当前卫星 APID 集合，满足条件才显示。",
    ]
    for item in steps:
        document.add_paragraph(item, style="List Number")

    document.add_heading("2. API 总览", level=1)
    add_table(
        document,
        ["用途", "方法", "接口", "调用时机"],
        [
            ["查询全部卫星及关联 APID", "GET", "/api/telemetry/meta/satellites", "TelemetryMonitor 页面初始化"],
            ["查询指定卫星及关联 APID", "GET", "/api/telemetry/meta/satellites/{satelliteCode}", "需要单独刷新某颗卫星元数据时"],
            ["设置实时订阅 bucket", "POST", "/api/telemetry/realtime/buckets", "用户选择卫星后启动实时显示"],
            ["连接实时遥测推送", "WebSocket", "/ws/telemetry", "实时订阅成功后建立连接"],
            ["查询历史遥测数据", "GET", "/api/telemetry/query", "用户点击查询历史数据"],
        ],
        [2200, 1100, 3300, 2760],
    )

    document.add_heading("3. 卫星元数据接口", level=1)
    document.add_heading("3.1 查询全部卫星", level=2)
    document.add_paragraph("前端页面初始化时优先调用该接口。该接口会从 satellite 表读取卫星信息，再从 information_connect 表读取卫星与 APID 的关系，并按 APID 查询 telemetry_param_def.source_packet_name。")
    add_code_block(document, "GET http://localhost:8080/api/telemetry/meta/satellites")
    add_table(
        document,
        ["字段", "含义", "来源"],
        [
            ["id", "前端下拉框使用的卫星唯一值，通常等于 satelliteCode", "satellite.satellite_code"],
            ["satelliteId", "卫星数据库主键", "satellite.satellite_id"],
            ["satelliteName", "卫星名称，用于页面展示", "satellite.satellite_name"],
            ["satelliteCode", "卫星编码，同时作为 bucket 标识", "satellite.satellite_code"],
            ["bucket", "实时订阅和历史查询使用的 bucket 值", "当前实现等于 satelliteCode"],
            ["apids", "当前卫星关联的 APID 列表", "information_connect.apid"],
            ["sourcePacketName", "该 APID 对应的首个包名", "telemetry_param_def.source_packet_name"],
            ["sourcePacketNames", "该 APID 对应的全部包名数组", "telemetry_param_def.source_packet_name"],
        ],
        [1900, 3500, 3960],
    )
    add_code_block(
        document,
        """[
  {
    "id": "xw01",
    "satelliteId": 1,
    "satelliteName": "数字星 xw01",
    "satelliteCode": "xw01",
    "bucket": "xw01",
    "apids": [
      {
        "apid": "01B0",
        "sourcePacketName": "综合电子遥测包",
        "sourcePacketNames": ["综合电子遥测包"]
      },
      {
        "apid": "01B1",
        "sourcePacketName": "姿轨控遥测包",
        "sourcePacketNames": ["姿轨控遥测包"]
      }
    ]
  }
]""",
    )

    document.add_heading("3.2 查询指定卫星", level=2)
    document.add_paragraph("如果前端只需要刷新单颗卫星的 APID 关系，可调用指定卫星接口。{satelliteCode} 传入数据库 satellite.satellite_code，例如 xw01。")
    add_code_block(document, "GET http://localhost:8080/api/telemetry/meta/satellites/xw01")

    document.add_heading("4. 前端页面使用方式", level=1)
    add_table(
        document,
        ["页面变量/区域", "使用规则"],
        [
            ["satelliteOptions", "保存 /api/telemetry/meta/satellites 返回的卫星列表，用于卫星下拉框。"],
            ["selectedSatellite", "根据 selectedSatelliteId 从 satelliteOptions 中找到当前卫星。"],
            ["selectedBucket", "取 selectedSatellite.bucket，作为实时订阅和历史查询的 bucket。"],
            ["selectedSatelliteApids", "取当前卫星 apids，来源于 information_connect 的 APID 关系。"],
            ["SUBSYSTEMS", "只渲染 selectedSatelliteApids，不再使用固定 APID 列表。"],
            ["selectedApidSet", "把当前卫星 APID 转为 Set，用于实时/历史数据过滤。"],
        ],
        [2500, 6860],
    )
    add_note(
        document,
        "关键规则",
        "如果某颗卫星在 information_connect 表中没有配置 APID，则 SUBSYSTEMS 应为空，页面不应显示其他卫星或默认 APID，避免把不同卫星的数据混在一起。",
    )

    document.add_heading("5. 实时遥测调用", level=1)
    document.add_heading("5.1 设置实时订阅 bucket", level=2)
    document.add_paragraph("选择卫星后，前端需要把当前卫星 bucket 提交给后端。当前页面一次选择一颗卫星，因此请求体是只有一个 bucket 的数组。")
    add_code_block(
        document,
        """POST http://localhost:8080/api/telemetry/realtime/buckets
Content-Type: application/json

["xw01"]""",
    )
    document.add_paragraph("后端返回实际接受的 bucket 数组，例如：")
    add_code_block(document, '["xw01"]')

    document.add_heading("5.2 建立 WebSocket", level=2)
    document.add_paragraph("实时订阅成功后，前端连接 WebSocket 接收推送数据。")
    add_code_block(document, "ws://localhost:8080/ws/telemetry")
    document.add_paragraph("推荐后端推送数据包含 Satellite 字段，值为当前 bucket，例如 xw01。前端使用 Satellite 和 _APID 双重过滤。")
    add_code_block(
        document,
        """{
  "Satellite": "xw01",
  "_APID": "01B0",
  "_TIME": "2026-06-01T10:30:00",
  "_PARAMS": {
    "BUS_VOLTAGE": {
      "paramCode": "BUS_VOLTAGE",
      "paramName": "母线电压",
      "rawValue": 12345,
      "value": 28.5,
      "unit": "V"
    }
  }
}""",
    )

    document.add_heading("6. 历史遥测查询", level=1)
    document.add_paragraph("历史查询使用当前卫星 bucket，并在前端再次按当前卫星 APID 集合过滤结果。")
    add_code_block(
        document,
        "GET http://localhost:8080/api/telemetry/query?startTime=2026-06-01T00:00&endTime=2026-06-01T10:00&buckets=xw01",
    )
    add_table(
        document,
        ["参数", "说明", "示例"],
        [
            ["startTime", "查询开始时间，datetime-local 字符串", "2026-06-01T00:00"],
            ["endTime", "查询结束时间，必须晚于 startTime", "2026-06-01T10:00"],
            ["buckets", "当前卫星 bucket，等于 satelliteCode", "xw01"],
        ],
        [1600, 5100, 2660],
    )

    document.add_heading("7. 数据过滤规则", level=1)
    document.add_paragraph("无论实时数据还是历史数据，前端都应采用同一套过滤规则：")
    for item in [
        "packet.Satellite 存在时，必须等于 selectedBucket。",
        "packet._APID 不能为空，并且规范化为大写后必须存在于 selectedApidSet。",
        "只有通过过滤的数据才能写入 systemStore、realtimePackets 或 historyPackets。",
        "currentApid 只能从当前卫星的 APID 列表或过滤后的数据中产生。",
    ]:
        document.add_paragraph(item, style="List Bullet")
    add_code_block(
        document,
        """const packetBelongsToSelectedSatellite = (packet) => {
  if (!packet || !selectedBucket.value) return false
  if (packet.Satellite && packet.Satellite !== selectedBucket.value) return false
  const apid = normalizeApid(packet._APID)
  return apid && selectedApidSet.value.has(apid)
}""",
    )

    document.add_heading("8. 数据库配置要求", level=1)
    add_table(
        document,
        ["表", "关键字段", "要求"],
        [
            ["satellite", "satellite_id, satellite_name, satellite_code", "satellite_code 必须唯一，并与 Influx bucket 或后端实时 bucket 保持一致。"],
            ["information_connect", "information_connect_id, satellite_code, apid", "每行表示一颗卫星与一个 APID 的关联关系。"],
            ["telemetry_param_def", "apid, source_packet_name", "用于补充 APID 在前端 SUBSYSTEMS 中显示的包名。"],
        ],
        [1900, 3100, 4360],
    )

    document.add_heading("9. 常见问题", level=1)
    qa = [
        ("选择卫星后 SUBSYSTEMS 为空", "检查 information_connect 是否存在该 satellite_code 的 APID 配置。"),
        ("实时数据收到但页面不显示", "检查 WebSocket 数据中的 Satellite 是否等于当前 bucket，并检查 _APID 是否属于当前卫星。"),
        ("不同卫星 APID 相同怎么办", "前端同时按 Satellite 和 _APID 过滤，APID 相同也不会混淆。"),
        ("bucket 应该传什么", "当前约定 bucket 等于 satellite.satellite_code，例如 xw01、xw02。"),
    ]
    for question, answer in qa:
        p = document.add_paragraph()
        run = p.add_run("问题：{}".format(question))
        run.bold = True
        run.font.name = "Microsoft YaHei"
        run._element.rPr.rFonts.set(qn("w:eastAsia"), "Microsoft YaHei")
        document.add_paragraph("答：{}".format(answer))

    document.add_heading("10. 推荐前端调用顺序", level=1)
    add_code_block(
        document,
        """页面 mounted
  -> GET /api/telemetry/meta/satellites
  -> 填充卫星下拉框 satelliteOptions
  -> 用户选择卫星
  -> 从 selectedSatellite.apids 渲染 SUBSYSTEMS
  -> POST /api/telemetry/realtime/buckets 传入 [selectedBucket]
  -> 连接 /ws/telemetry
  -> 对每条数据执行 Satellite + APID 过滤
  -> 更新参数表、状态灯和曲线""",
    )

    document.save(OUTPUT)


if __name__ == "__main__":
    build_document()
