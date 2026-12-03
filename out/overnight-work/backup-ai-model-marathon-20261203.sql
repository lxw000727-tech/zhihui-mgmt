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
-- Table structure for table `ai_model`
--

DROP TABLE IF EXISTS `ai_model`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_model` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `key_id` bigint DEFAULT NULL COMMENT '关联 {@link AiApiKeyDO#getId()}',
  `name` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '模型名称',
  `model` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '模型标志',
  `platform` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '枚举 {@link AiPlatformEnum}',
  `type` int DEFAULT NULL COMMENT '枚举 {@link AiModelTypeEnum}',
  `sort` int DEFAULT NULL COMMENT '排序值',
  `status` int DEFAULT NULL COMMENT '枚举 {@link CommonStatusEnum}',
  `temperature` double DEFAULT NULL COMMENT '用于调整生成回复的随机性和多样性程度：较低的温度值会使输出更收敛于高频词汇，较高的则增加多样性',
  `max_tokens` int DEFAULT NULL COMMENT '单条回复的最大 Token 数量',
  `max_contexts` int DEFAULT NULL COMMENT '上下文的最大 Message 数量',
  `creator` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=9 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI 模块表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ai_model`
--

LOCK TABLES `ai_model` WRITE;
/*!40000 ALTER TABLE `ai_model` DISABLE KEYS */;
INSERT INTO `ai_model` VALUES (3,3,'百炼向量','text-embedding-v3','TongYi',5,1,0,NULL,NULL,NULL,'9500','2026-12-02 11:44:13','9500','2026-12-02 11:44:13',_binary '\0',1),(4,3,'DeepSeek V4.1 Flash','deepseek-v4-flash','TongYi',1,1,0,0.7,4096,20,'9500','2026-12-02 17:14:11','9500','2026-12-02 17:55:23',_binary '\0',1),(5,3,'qwen3.8 flash','qwen3.8-flash','TongYi',1,2,0,0.7,4096,20,'9500','2026-12-02 17:15:16','9500','2026-12-02 17:15:16',_binary '\0',1),(6,11,'DeepSeek V4.1 Flash','deepseek-v4.1-flash','OpenAI',1,1,0,0.7,4096,20,'9500','2026-12-02 18:08:38','9500','2026-12-02 18:08:38',_binary '\0',1),(7,11,'Qwen3.8 Flash','qwen3.8-flash','OpenAI',1,2,0,0.7,4096,20,'9500','2026-12-02 18:08:38','9500','2026-12-02 18:08:38',_binary '\0',1),(8,3,'百炼重排 gte-rerank-v2','gte-rerank-v2','TongYi',6,1,0,NULL,NULL,NULL,'1','2026-12-02 23:56:23','1','2026-12-03 00:12:05',_binary '\0',1);
/*!40000 ALTER TABLE `ai_model` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-03 23:03:39
