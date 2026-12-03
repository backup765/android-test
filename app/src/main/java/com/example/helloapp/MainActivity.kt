package com.example.helloapp

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.Spinner
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var checkBoxes: List<List<CheckBox>>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val spinner: Spinner = findViewById(R.id.codeSpinner)
        val codes = listOf("TRK", "FRA", "LHR", "JFK", "NRT", "SFO")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, codes).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        spinner.adapter = adapter

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                val selectedCode = codes[position]
                // React to selected 3-letter code here
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        val rowIds = listOf(
            listOf(R.id.cb_r1_c1, R.id.cb_r1_c2, R.id.cb_r1_c3, R.id.cb_r1_c4, R.id.cb_r1_c5, R.id.cb_r1_c6),
            listOf(R.id.cb_r2_c1, R.id.cb_r2_c2, R.id.cb_r2_c3, R.id.cb_r2_c4, R.id.cb_r2_c5, R.id.cb_r2_c6),
            listOf(
                R.id.cb_r3_1, R.id.cb_r3_2, R.id.cb_r3_3, R.id.cb_r3_4,
                R.id.cb_r3_5, R.id.cb_r3_6, R.id.cb_r3_7, R.id.cb_r3_8
            )
        )

        checkBoxes = rowIds.map { ids ->
            ids.map { id ->
                findViewById<CheckBox>(id).apply {
                    setOnCheckedChangeListener { _, _ ->
                        // Handle checkbox toggle here
                    }
                }
            }
        }
    }
}