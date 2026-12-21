package com.tataassistant.app.scan

internal data class LandingEvidence(val inkGain:Int,val changed:Int,val digits:Int,val checked:Boolean,val dim:Int){
    fun retryEmpty(before:Int,full:Boolean,retries:Int):Boolean =
        retries<2 && !full && before<=13 && before+inkGain<=13 && changed<12 && digits<5 && !accepted()

    fun accepted():Boolean =
        (inkGain>=13 && checked && dim>=11) ||
        (changed>=38 && digits>=14 && (checked || dim>=11))
}