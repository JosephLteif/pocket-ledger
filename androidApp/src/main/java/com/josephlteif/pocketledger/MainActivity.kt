package com.josephlteif.pocketledger

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView
import com.josephlteif.pocketledger.shared.LedgerTotals

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val total = LedgerTotals.sumMinorUnits(listOf(1250L, -350L))
        val message = total?.let {
            "Sample total: $it minor units\nSingle currency; read-only sample"
        } ?: "Sample total unavailable: overflow"

        setContentView(
            TextView(this).apply {
                text = message
                textSize = 20f
                gravity = Gravity.CENTER
                setPadding(32, 32, 32, 32)
            },
        )
    }
}
