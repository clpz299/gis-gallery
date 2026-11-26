// Web 端没有 Electron 的原生文件对话框时，退回到浏览器下载能力导出 JSON。
export function downloadJsonFile(fileName: string, content: unknown) {
  const blob = new Blob([JSON.stringify(content, null, 2)], { type: 'application/json' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = fileName
  document.body.appendChild(a)
  a.click()
  a.remove()
  URL.revokeObjectURL(url)
}

// 通过隐藏 file input 读取本地 JSON / GeoJSON，供围栏导入等纯 Web 场景复用。
export async function openJsonFile(): Promise<{ ok: true; json: unknown } | { ok: false; message: string }> {
  return new Promise((resolve) => {
    const input = document.createElement('input')
    input.type = 'file'
    input.accept = '.json,.geojson,application/json'
    input.onchange = async () => {
      const file = input.files?.[0]
      if (!file) return resolve({ ok: false, message: '未选择文件' })
      const raw = await file.text()
      try {
        resolve({ ok: true, json: JSON.parse(raw) })
      } catch {
        resolve({ ok: false, message: 'JSON 解析失败' })
      }
    }
    input.click()
  })
}
