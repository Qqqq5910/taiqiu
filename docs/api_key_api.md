# API Key 动态下发接口文档

本文档说明 **LLM API Key 动态挑选与加密下发服务** 的调用方式、请求参数、返回结果、加密格式以及服务端配置方式。

---

## 1. 业务流程与对接说明

系统支持根据已注册手机号（`phone`）动态下发一组 LLM 调用配置，包括：

- `base_url`：LLM 服务基础地址
- `model`：模型名称
- `api_key`：经过 AES-GCM 加密后的 API Key

### 1.1 工作原理

1. 客户端发起 `POST /api/keys/distribute` 请求，请求体只需包含 `phone`。
2. 服务端在数据库中检索该手机号对应的用户：
  - 验证用户是否存在。
  - 验证用户状态是否为激活（`is_active=True`）。
3. 验证通过后，服务端读取 `backend/llm_key_configs.json` 中配置的 LLM Key 配置列表。
4. 服务端随机选择一组配置。
5. 服务端使用 `backend/.env` 中的 `LLM_KEY_ENCRYPTION_SECRET` 派生 AES-256 密钥，并用 AES-GCM 加密原始 `api_key`。
6. 服务端返回 `base_url`、`model` 和加密后的 `api_key`。
7. 客户端使用同一个共享密钥解密 `api_key` 后再调用 LLM 服务。

> 注意：AES 共享密钥需要由服务端和客户端安全预置，不应通过该接口下发。

---

## 2. 公共约定

### 2.1 默认服务地址

- 本地调试地址：`http://127.0.0.1:7000`
- 接口前缀：`/api/keys`

### 2.2 统一响应结构

接口遵循系统的统一响应包络结构：

```json
{
  "code": 200,
  "message": "API key distributed successfully",
  "data": {
    "base_url": "https://ark.cn-beijing.volces.com/api/v3",
    "model": "doubao-seed-1-6-250615",
    "api_key": "base64-aes-gcm-payload"
  },
  "timestamp": 1782352829,
  "success": true
}
```

---

## 3. 接口详情

### 3.1 动态下发 LLM API Key

根据验证通过的手机号，随机获取一组配置好的可用 LLM 配置。

- **请求方法**：`POST`
- **请求路径**：`/api/keys/distribute`
- **请求格式**：`application/json`

#### 请求体


| 参数名     | 类型       | 是否必填  | 默认值 | 说明             | 示例            |
| ------- | -------- | ----- | --- | -------------- | ------------- |
| `phone` | `string` | **是** | -   | 已注册并处于激活状态的手机号 | `18321900598` |


请求示例：

```json
{
  "phone": "18321900598"
}
```

#### 响应结果说明

##### 1. 成功响应（HTTP 200）

```json
{
  "code": 200,
  "success": true,
  "data": {
    "base_url": "https://ark.cn-beijing.volces.com/api/v3",
    "model": "doubao-seed-1-6-250615",
    "api_key": "eyJ2IjoxLCJhbGciOiJBRVMtMjU2LUdDTSIsIm5vbmNlIjoiLi4uIiwiY2lwaGVydGV4dCI6Ii4uLiJ9"
  },
  "message": "API key distributed successfully",
  "timestamp": 1782352829
}
```

字段说明：


| 字段         | 类型       | 说明                                    |
| ---------- | -------- | ------------------------------------- |
| `base_url` | `string` | LLM 服务基础地址                            |
| `model`    | `string` | 需要使用的模型名称                             |
| `api_key`  | `string` | Base64 编码后的 AES-GCM 加密载荷，不是原始 API Key |


##### 2. 参数错误或手机号为空（HTTP 422 / HTTP 400）

若请求体未传 `phone` 字段，FastAPI 会返回参数校验错误：

```json
{
  "code": 422,
  "success": false,
  "message": "Request validation failed",
  "data": {
    "errors": [
      {
        "type": "missing",
        "loc": ["body", "phone"],
        "msg": "Field required",
        "input": {}
      }
    ]
  },
  "timestamp": 1782352840
}
```

##### 3. 手机号在系统中不存在（HTTP 404）

```json
{
  "code": 404,
  "success": false,
  "message": "User with this phone number does not exist.",
  "timestamp": 1782352845
}
```

##### 4. 用户账号已被禁用（HTTP 403）

```json
{
  "code": 403,
  "success": false,
  "message": "User account is deactivated.",
  "timestamp": 1782352850
}
```

##### 5. 服务端未配置可用 LLM Key 配置（HTTP 500）

```json
{
  "code": 500,
  "success": false,
  "message": "No LLM key configurations are configured on the server.",
  "timestamp": 1782352855
}
```

##### 6. 服务端未配置加密共享密钥（HTTP 500）

```json
{
  "code": 500,
  "success": false,
  "message": "LLM key encryption secret is not configured.",
  "timestamp": 1782352858
}
```

---

## 4. 服务端配置

### 4.1 LLM Key 配置文件

LLM 配置列表保存在项目内独立文件：`backend/llm_key_configs.json`。

示例：

```json
[
  {
    "base_url": "https://ark.cn-beijing.volces.com/api/v3",
    "model": "doubao-seed-1-6-250615",
    "api_key": "ark-your-real-api-key"
  }
]
```

配置说明：


| 字段         | 类型       | 是否必填 | 说明                    |
| ---------- | -------- | ---- | --------------------- |
| `base_url` | `string` | 是    | LLM 服务基础地址            |
| `model`    | `string` | 是    | 模型名称                  |
| `api_key`  | `string` | 是    | 原始 LLM API Key，仅服务端读取 |


### 4.2 AES 共享密钥配置

服务端通过 `backend/.env` 配置 AES-GCM 共享密钥：

```env
LLM_KEY_ENCRYPTION_SECRET=I9rAsbOrEJ1XCnFH-W0Bv-2azdEhR_VMhiAyCsjPNFM
```

要求：

- 建议使用至少 32 个字符的随机字符串。
- 客户端必须预置相同的共享密钥，才能解密接口返回的 `api_key`。
- 不要把共享密钥写入日志、提交到公开仓库或通过接口返回给客户端。

---

## 5. 加密载荷格式

接口响应中的 `data.api_key` 是一个 Base64 字符串。解码后是如下 JSON：

```json
{
  "v": 1,
  "alg": "AES-256-GCM",
  "nonce": "base64-nonce",
  "ciphertext": "base64-ciphertext-and-tag"
}
```

字段说明：


| 字段           | 说明                                         |
| ------------ | ------------------------------------------ |
| `v`          | 加密载荷版本，目前为 `1`                             |
| `alg`        | 加密算法，目前为 `AES-256-GCM`                     |
| `nonce`      | Base64 编码的 12-byte 随机 nonce                |
| `ciphertext` | Base64 编码的密文，包含 AES-GCM authentication tag |


密钥派生规则：

```text
AES_KEY = SHA256(LLM_KEY_ENCRYPTION_SECRET)
```

---

## 6. 调试命令示例

### 6.1 获取成功

```bash
curl -X POST "http://127.0.0.1:7000/api/keys/distribute" \
  -H "Content-Type: application/json" \
  -d '{"phone":"18321900598"}'
```

### 6.2 传入不存在的手机号

```bash
curl -X POST "http://127.0.0.1:7000/api/keys/distribute" \
  -H "Content-Type: application/json" \
  -d '{"phone":"13900000000"}'
```

---

## 7. 客户端解密示例（Python）

```python
import base64
import hashlib
import json

from cryptography.hazmat.primitives.ciphers.aead import AESGCM


def decrypt_api_key(encrypted_api_key: str, shared_secret: str) -> str:
    payload = json.loads(base64.b64decode(encrypted_api_key).decode("utf-8"))
    if payload.get("alg") != "AES-256-GCM":
        raise ValueError("unsupported encryption algorithm")

    key = hashlib.sha256(shared_secret.encode("utf-8")).digest()
    plaintext = AESGCM(key).decrypt(
        base64.b64decode(payload["nonce"]),
        base64.b64decode(payload["ciphertext"]),
        None,
    )
    return plaintext.decode("utf-8")
```

