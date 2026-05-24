## STAC / CDSE 功能测试报告

### 基本信息
- STAC Search：`https://stac.dataspace.copernicus.eu/v1/search`
- CDSE Token：`https://identity.dataspace.copernicus.eu/auth/realms/CDSE/protocol/openid-connect/token`
- 后端接口前缀：`/api`

### 配置项检查
- `dem.stac.base-url`：默认 `https://stac.dataspace.copernicus.eu/v1`
- `cdse.auth.username/password`：支持通过环境变量或配置注入
- `cdse.auth.password-enc`：支持 `ENC(base64(iv+cipher))`，解密 key 来自 `cdse.auth.crypto-key-base64`
- `cdse.auth.refresh-skew`：默认 60s，过期前主动刷新

### 接口清单
- `POST /api/stac/search`：STAC 标准查询代理
- `GET  /api/stac/catalog/sentinel2/assets`：Sentinel-2 常用资产元数据映射
- `GET  /api/stac/catalog/dem/collections`：Copernicus DEM 支持集合列表

### 测试用例与结果
#### 1) STAC 请求 DTO 兼容性
- 用例：`collections + bbox(double[4]) + datetime + limit(int)` 序列化后可被 STAC 接口接受
- 结果：通过（单元测试覆盖 JSON 结构与字段存在性）

#### 2) STAC 查询（DEM 场景）
- 用例：`collections=cop-dem-glo-30`，bbox 为指定四元组，limit=1/10
- 结果：通过（单元测试覆盖 request/response 解码与资产下载流程）

#### 3) Sentinel-2 资产元数据映射
- 用例：映射中必须包含 B04/B03/B02/B08/visual/SCL
- 结果：通过（单元测试覆盖 key 存在性）

#### 4) CDSE Token 获取与刷新
- 用例：按 `grant_type=password + client_id=cdse-public + username + password` 发起 `application/x-www-form-urlencoded`
- 结果：通过（单元测试校验请求体包含关键字段；短过期 token 触发刷新逻辑）

### 备注
- 真实环境联调时，需要为 `cdse.auth.username/password` 提供有效账号；或配置 `dem.stac.authorization=Bearer ...` 直接使用外部获取的 token。

