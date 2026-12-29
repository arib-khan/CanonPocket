package dev.arib.canonpocket.document

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PagePlanTest {
    @Test fun evenAndOddSelections() {
        assertEquals(listOf(1,3,5),pageSelection("even",7))
        assertEquals(listOf(0,2,4,6),pageSelection("odd",7))
        assertEquals(listOf(6,4,2,0),pageSelection("odd",7,true))
        assertEquals(listOf(0,1,2,4),pageSelection("1-3,5",7))
    }
    @Test fun duplexEvenLength() {
        val p=duplexPlan(6)
        assertEquals(listOf(2,4,6),p.first(false))
        assertEquals(listOf(5,3,1),p.second(true))
        assertTrue(p.finalOdd.isEmpty())
    }
    @Test fun duplexOddLength() {
        val p=duplexPlan(7)
        assertEquals(listOf(6,4,2),p.first(true))
        assertEquals(listOf(1,3,5),p.second(false))
        assertEquals(listOf(7),p.finalOdd)
    }
    @Test fun duplexNeverLosesOrRepeatsPages() {
        for(n in 2..1000){
            val p=duplexPlan(n)
            assertEquals((1..n).toList(),(p.even+p.pairedOdd+p.finalOdd).sorted())
            assertEquals(p.even.size,p.pairedOdd.size)
        }
    }
    @Test(expected=IllegalArgumentException::class) fun rejectOnePageDuplex(){duplexPlan(1)}
}
