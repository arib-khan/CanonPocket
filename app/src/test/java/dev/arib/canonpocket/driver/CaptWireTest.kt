package dev.arib.canonpocket.driver
import org.junit.Test
import org.junit.Assert.*
class CaptWireTest {
    @Test fun frame() { assertArrayEquals(byteArrayOf(0xa1.toByte(),0xd0.toByte(),4,0),CaptWire.frame(0xd0a1)) }
    @Test fun pageParams() { val p=CaptWire.pageParameters(Paper.A4,false);assertEquals(40,p.size);assertEquals(592,CaptWire.u16(p,26));assertEquals(6776,CaptWire.u16(p,28)) }
    @Test fun alignedCodec(){ assertEquals(0,HiScoa.compress(ByteArray(592*70),592,70).size%4) }
    @Test fun hardwareBasicStatus(){ val s=CaptStatus.parse(byteArrayOf(0x31,0x8a.toByte(),0,0,15,0,0,0));assertEquals(0x8a31,s.status0);assertNull(s.decoding);assertNull(s.received) }
    @Test fun ambiguousErrorBit(){ val raw=ByteArray(52); raw[10]=0x80.toByte(); val s=CaptStatus.parse(raw); assertTrue(s.nErrorBit); assertFalse(s.noPaper) }
    @Test fun rejectShortStatus(){ assertTrue(runCatching{CaptStatus.parse(byteArrayOf(1))}.isFailure) }
}
