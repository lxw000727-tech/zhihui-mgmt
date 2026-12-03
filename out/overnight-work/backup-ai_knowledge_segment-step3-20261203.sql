-- MySQL dump 10.13  Distrib 8.4.5, for Win64 (x86_64)
--
-- Host: 127.0.0.1    Database: ruoyi-vue-pro
-- ------------------------------------------------------
-- Server version	8.4.5

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Table structure for table `ai_knowledge_segment`
--

DROP TABLE IF EXISTS `ai_knowledge_segment`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_knowledge_segment` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `knowledge_id` bigint DEFAULT NULL COMMENT '关联 {@link AiKnowledgeDO#getId()}',
  `document_id` bigint DEFAULT NULL COMMENT '关联 {@link AiKnowledgeDocumentDO#getId()}',
  `content` text COLLATE utf8mb4_unicode_ci COMMENT '切片内容',
  `content_length` int DEFAULT NULL COMMENT '切片内容长度',
  `vector_id` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '向量库的编号',
  `tokens` int DEFAULT NULL COMMENT 'token 数量',
  `retrieval_count` int DEFAULT NULL COMMENT '召回次数',
  `status` int DEFAULT NULL COMMENT '枚举 {@link CommonStatusEnum}',
  `creator` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_document_id` (`document_id`),
  KEY `idx_knowledge_id` (`knowledge_id`),
  FULLTEXT KEY `ft_content` (`content`) /*!50100 WITH PARSER `ngram` */ 
) ENGINE=InnoDB AUTO_INCREMENT=244 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI 模块表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ai_knowledge_segment`
--

LOCK TABLES `ai_knowledge_segment` WRITE;
/*!40000 ALTER TABLE `ai_knowledge_segment` DISABLE KEYS */;
INSERT INTO `ai_knowledge_segment` VALUES (241,3,28,'# 销售订单录入规范（TEST-MARATHON-20261202）\n1. 客户原单先登记到「销售管理 → 原始订单」，填写客户单号、客户、来源渠道与原文件。\n2. 客户料号须与内部物料对照一致；匹配不上时先在「客户物料对照」建立映射。\n3. 转换时成交价必须显式填写且大于 0，客户参考价仅提示不作默认。\n4. 超转、重复行、缺价、客户冻结/超信用均会被拦截；按提示修正后重试。\n5. 转换生成销售订单草稿后，按流程审核。',212,'3fd848f7-5062-47ed-9cec-c35fcf2e44df',209,NULL,0,'9500','2026-12-02 17:51:05','9500','2026-12-02 17:51:06',_binary '\0',1),(242,3,29,'# 销售退货与退款 SOP（TEST-MARATHON-20261202）\n1. 退货单须关联已审核销售订单，数量不得超过已出库数量。\n2. 退款上限（cap）按实收与退货金额口径计算；退款金额不得超过剩余可退。\n3. 全额退款达上限时系统自动置位退款完成；部分退款需人工确认退款完成。\n4. 售后关闭后不允许再新建退款单。',162,'254da528-f936-48b3-9d4b-1854a4726983',136,NULL,0,'9500','2026-12-02 17:51:05','9500','2026-12-02 17:51:06',_binary '\0',1),(243,3,30,'# 开票操作规范（TEST-MARATHON-20261202）\n1. 销项发票关联销售出库单，进项发票关联采购入库单，累计开票额不得超过单据应收。\n2. 红字发票须关联原蓝字发票与退款成功的退款单，红冲不超过原票余额。\n3. 作废发票仅标记状态并重算单据已开票额，不物理删除。',139,'bdd341d7-7e23-4656-90bd-34d912c55de5',130,NULL,0,'9500','2026-12-02 17:51:06','9500','2026-12-02 17:51:06',_binary '\0',1);
/*!40000 ALTER TABLE `ai_knowledge_segment` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-03 13:51:45
