package com.sliptracker.app.data

data class ExpenseItem(
    val row: Int = 0,
    val date: String = "",
    val time: String = "",
    val bank: String = "",
    val recipient: String = "",
    val amount: Double = 0.0,
    val category: String = "อื่นๆ",
    val note: String = "",
    val sender: String = ""
)

val EXPENSE_CATEGORIES = listOf(
    "อาหารและเครื่องดื่ม",
    "เดินทาง",
    "ช้อปปิ้ง",
    "บิลและสาธารณูปโภค",
    "โอนให้บุคคล",
    "สุขภาพ",
    "อื่นๆ"
)
