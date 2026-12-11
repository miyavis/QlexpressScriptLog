MERGE INTO QL_RULE (RULE_ID, RULE_NAME, RULE_CONTENT, PARAM_DEF, VERSION, ENABLED, DESCRIPTION, CREATED_AT, UPDATED_AT)
KEY(RULE_ID) VALUES (
  'vip_discount',
  'VIP 折扣',
  '记录日志("读取用户", user); 折扣 = 计算折扣(user); 返回 折扣;',
  '[{"name":"user","label":"用户","type":"string","required":true}]',
  1,
  TRUE,
  'Spring Boot SDK 装配示例',
  1,
  1
);