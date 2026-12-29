package com.erkamyazilim.androp.link

import java.io.DataInputStream
import java.math.BigInteger
import java.net.Socket
import java.nio.ByteBuffer
import java.security.*
import java.security.interfaces.ECPublicKey
import java.security.spec.*
import javax.crypto.*
import javax.crypto.spec.*

private const val MAX=8*RECORD
private const val TAG=16
private fun valid(ok:Boolean) { if(!ok) throw LinkBroken("Ağ doğrulaması başarısız") }
private fun mac(key:ByteArray,data:ByteArray)=Mac.getInstance("HmacSHA256").run {
    init(SecretKeySpec(key,"HmacSHA256")); doFinal(data)
}

private val P256:ECParameterSpec by lazy {
    // AlgorithmParameters "EC" Android 8'de geldi; Android 7'de eğri üretilen bir anahtardan alınır.
    (KeyPairGenerator.getInstance("EC").run { initialize(ECGenParameterSpec("secp256r1")); generateKeyPair() }.public as ECPublicKey).params
}

internal class Handshake(socket:Socket,key:ByteArray,private val server:Boolean) {
    private val input=DataInputStream(socket.getInputStream())
    private val output=socket.getOutputStream()
    private val hash:ByteArray
    private val prk:ByteArray
    private fun derive(label:String)=mac(prk,"Androp/1/$label".toByteArray()+hash+byteArrayOf(1))
    private fun finish(role:String)=mac(derive(role),hash)
    private fun receive(n:Int)=ByteArray(n).also { input.readFully(it) }

    init {
        require(key.size==32)
        val curve=P256.curve
        fun check(peer:ByteArray):ECPublicKeySpec {
            valid(peer[0].toInt()==1 && peer[1].toInt()==(if(server) 1 else 2) && peer[34].toInt()==4)
            val x=BigInteger(1,peer.copyOfRange(35,67)); val y=BigInteger(1,peer.copyOfRange(67,99))
            val p=(curve.field as ECFieldFp).p
            valid(x<p && y<p && (y*y-x*x*x-curve.a*x-curve.b).mod(p)==BigInteger.ZERO)
            return ECPublicKeySpec(ECPoint(x,y),P256)
        }
        // Sunucu, geçerli bir selam görmeden pahalı anahtar üretmez.
        val early=if(server) receive(99).let { it to check(it) } else null
        val random=SecureRandom()
        val pair=KeyPairGenerator.getInstance("EC").run { initialize(ECGenParameterSpec("secp256r1"),random); generateKeyPair() }
        val pub=pair.public as ECPublicKey
        val mine=ByteArray(99).also { random.nextBytes(it) }
        mine[0]=1; mine[1]=if(server) 2 else 1; mine[34]=4
        fun put(x:BigInteger,end:Int) { val b=x.toByteArray(); val n=minOf(32,b.size); b.copyInto(mine,end-n,b.size-n) }
        mine.fill(0,35); put(pub.w.affineX,67); put(pub.w.affineY,99)
        output.write(mine)
        val (peer,spec)=early ?: receive(99).let { it to check(it) }
        hash=MessageDigest.getInstance("SHA-256").digest(if(server) peer+mine else mine+peer)
        val secret=KeyAgreement.getInstance("ECDH").run {
            init(pair.private); doPhase(KeyFactory.getInstance("EC").generatePublic(spec),true); generateSecret()
        }
        prk=mac(key,secret)
        if(!server) output.write(finish("client"))
        valid(MessageDigest.isEqual(finish(if(server) "client" else "server"),receive(32)))
    }
    fun confirm() { if(server) output.write(finish("server")) }
    fun pipe(socket:Socket)=NetPipe(socket,derive(if(server) "s2c" else "c2s"),derive(if(server) "c2s" else "s2c"),derive("bind"))
}

private class Direction(bytes:ByteArray) {
    private val key=SecretKeySpec(bytes,"AES")
    private val cipher=Cipher.getInstance("AES/GCM/NoPadding")
    private val nonce=ByteBuffer.allocate(12)
    private var seq=0L
    val frame=ByteArray(4+MAX+TAG)
    val header=ByteBuffer.wrap(frame)
    fun crypt(mode:Int,src:ByteArray,start:Int,n:Int,dst:ByteArray,offset:Int):Int {
        if(seq>=0xffff_ffffL) throw LinkBroken("Ağ sayacı doldu")
        nonce.putLong(4,seq++)
        cipher.init(mode,key,GCMParameterSpec(128,nonce.array()))
        cipher.updateAAD(frame,0,4)
        return cipher.doFinal(src,start,n,dst,offset)
    }
}

/** Tek okur, tek yazar. */
class NetPipe internal constructor(private val socket:Socket,send:ByteArray,receive:ByteArray,
    /** Yalnızca bu hattın iki ucunun bildiği değer; araya giren iki hatta farklı değer görür. */
    val binding:ByteArray):Pipe {
    val host:java.net.InetAddress get()=socket.inetAddress
    private val input=DataInputStream(socket.getInputStream())
    private val output=socket.getOutputStream()
    private val tx=Direction(send); private val rx=Direction(receive)
    private val plain=ByteArray(MAX+TAG)
    private var at=0; private var end=0
    override val burst=MAX
    @Volatile private var closed=false
    override fun close() { closed=true; runCatching { socket.close() } }
    private inline fun <T> guard(block:()->T):T {
        if(closed) throw LinkBroken("Ağ kapalı")
        try { return block() } catch(e:Exception) {
            close()
            if(e is LinkBroken) throw e
            throw LinkBroken(if(e is java.io.IOException) "Ağ kesildi" else "Ağ doğrulaması başarısız",e)
        }
    }
    override fun write(from:ByteArray,bytes:Int)=guard {
        require(bytes in 1..minOf(MAX,from.size))
        tx.header.putInt(0,bytes)
        val n=tx.crypt(Cipher.ENCRYPT_MODE,from,0,bytes,tx.frame,4)
        output.write(tx.frame,0,4+n)
    }
    override fun read(into:ByteArray):Int=guard {
        if(into.isEmpty()) return@guard 0
        if(at==end) {
            input.readFully(rx.frame,0,4)
            val n=rx.header.getInt(0); valid(n in 1..MAX)
            input.readFully(rx.frame,4,n+TAG)
            end=rx.crypt(Cipher.DECRYPT_MODE,rx.frame,4,n+TAG,plain,0)
            at=0
        }
        val count=minOf(into.size,end-at)
        plain.copyInto(into,0,at,at+count); at+=count
        count
    }
}
