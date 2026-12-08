package com.faceoslab.app.data

/** Explicitly imported public examples; never silently inserted into the user's face library. */
object PublicSamples {
    data class Sample(val id: String,val name: String,val asset: String,val credit: String,val source: String)
    val all=listOf(
        Sample("astronaut","公开样例 · Eileen Collins","public_faces/astronaut.jpg","NASA / 公有领域；scikit-image astronaut 样例",
            "https://scikit-image.org/docs/stable/api/skimage.data.html#skimage.data.astronaut"),
        Sample("hopper","公开样例 · Grace Hopper","public_faces/grace_hopper.jpg","James S. Davis / 美国海军 / 公有领域",
            "https://commons.wikimedia.org/wiki/File:Grace_Hopper.jpg")
    )
}
