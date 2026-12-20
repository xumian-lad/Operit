package com.ai.assistance.operit.data.converter

/**
 * 支持的聊天记录格式
 */
enum class ChatFormat {
    /** Operit 原生格式 */
    OPERIT,
    
    /** ChatGPT conversations.json 格式 */
    CHATGPT,
    
    /** ChatBox 导出格式 */
    CHATBOX,
    
    /** Claude 导出格式 */
    CLAUDE,
    
    /** Markdown 格式 */
    MARKDOWN,
    
    /** 通用 JSON 格式 (role-content 结构) */
    GENERIC_JSON,
    
    /** CSV 格式 */
    CSV,
    
    /** 纯文本格式：每行 `角色名：内容` */
    PLAIN_TEXT,

    /** SillyTavern 聊天记录（.jsonl，每行一个 JSON） */
    SILLYTAVERN,
    
    /** 未知格式 */
    UNKNOWN
}

/**
 * 导出格式
 */
enum class ExportFormat {
    /** JSON 格式（Operit原生） */
    JSON,
    
    /** Markdown 格式 */
    MARKDOWN,
    
    /** HTML 格式 */
    HTML,
    
    /** 纯文本格式 */
    TXT,
    
    /** CSV 格式 */
    CSV
}
