/**
 * YPJ-580 S3(spec 0344):详情页首屏由 `GET /items/{id}/detail` 一次带回,各 hook 改吃 `initial`。
 * 聚合未到(或正在切票)时页面传本哨兵——hook 先别自己发请求,等 `initial` 换成本体;
 * 传 `undefined` 仍是旧语义(自己拉),既有测试与未接聚合的调用方不受影响。
 */
export const PREFETCH_WAIT: unique symbol = Symbol("prefetch-wait");
