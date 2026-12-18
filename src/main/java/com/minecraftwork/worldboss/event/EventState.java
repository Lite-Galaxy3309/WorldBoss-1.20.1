package com.minecraftwork.worldboss.event;

/** 事件状态机。 */
public enum EventState {
    /** 空闲。 */
    IDLE,
    /** 已宣布，10 分钟准备期，可进入区域选人。 */
    ANNOUNCED,
    /** Boss 已激活，战斗进行中。 */
    FIGHT,
    /** 击杀后的结算演出（失明 5 秒）。 */
    SETTLE,
    /** 失败 / 取消，直接还原。 */
    CANCEL,
    /** 逐个还原参与者物品栏。 */
    RESTORE
}
