package com.akillibaston.data.nav

import com.akillibaston.domain.nav.GraphEdge
import com.akillibaston.domain.nav.GraphNode
import com.akillibaston.domain.nav.WalkGraph
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Loads binary graph.bin (ABGR v1) using little-endian ByteBuffer.
 * Matches Python build_graph.py and router_ref.py byte-for-byte.
 */
object BinaryGraphLoader {

    fun load(file: File): WalkGraph {
        require(file.length() in 64L..(32L * 1024 * 1024)) { "Grafik boyutu desteklenmiyor." }
        return load(file.readBytes())
    }

    fun load(bytes: ByteArray): WalkGraph {
        require(bytes.size >= 64)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        val magic = ByteArray(4).also { buf.get(it) }.decodeToString()
        val version = buf.short.toInt() and 0xFFFF
        val flags = buf.short.toInt() and 0xFFFF
        require(magic == "ABGR" && version == 1) {
            "Unsupported graph.bin header: magic=$magic version=$version flags=$flags"
        }

        val minLat = buf.int / 1e7
        val minLon = buf.int / 1e7
        val maxLat = buf.int / 1e7
        val maxLon = buf.int / 1e7
        val nodeCount = buf.int
        val edgeCount = buf.int
        val gridRows = buf.short.toInt() and 0xFFFF
        val gridCols = buf.short.toInt() and 0xFFFF
        val nameCount = buf.int
        buf.position(buf.position() + 24) // reserved

        require(nodeCount > 0 && edgeCount > 0 && nameCount >= 0)
        require(gridRows in 1..512 && gridCols in 1..512)
        val fixedBytes = nodeCount * 21L + edgeCount * 24L + (gridRows * gridCols + 2L) * 4L + nameCount * 2L
        require(fixedBytes <= buf.remaining()) { "Grafik bölüm boyutları geçersiz." }
        val osmIds = LongArray(nodeCount)
        val lats = DoubleArray(nodeCount)
        val lons = DoubleArray(nodeCount)
        for (i in 0 until nodeCount) {
            osmIds[i] = buf.long
            lats[i] = buf.int / 1e7
            lons[i] = buf.int / 1e7
        }

        val edges = ArrayList<GraphEdge>(edgeCount)
        for (i in 0 until edgeCount) {
            val u = buf.int
            val v = buf.int
            val lengthDm = buf.int.toLong() and 0xFFFFFFFFL
            val costDm = buf.int.toLong() and 0xFFFFFFFFL
            val bearingDeg = buf.short.toInt() and 0xFFFF
            val roadType = buf.get().toInt() and 0xFF
            val attrMask = buf.get().toInt() and 0xFF
            val nameIdx = buf.int
            edges.add(
                GraphEdge(
                    idx = i,
                    u = u,
                    v = v,
                    lengthM = lengthDm / 10.0,
                    costM = costDm / 10.0,
                    bearingDeg = bearingDeg,
                    roadType = roadType,
                    attrMask = attrMask,
                    nameIdx = nameIdx
                )
            )
        }

        val csrOffsets = IntArray(nodeCount + 1) { buf.int }
        val nodes = ArrayList<GraphNode>(nodeCount)
        for (i in 0 until nodeCount) {
            val nodeFlags = buf.get().toInt() and 0xFF
            nodes.add(GraphNode(i, osmIds[i], lats[i], lons[i], nodeFlags))
        }

        val gridCellCount = gridRows * gridCols
        val gridOffsets = IntArray(gridCellCount + 1) { buf.int }
        val flatGridLen = gridOffsets.last()
        require(gridOffsets.first() == 0 && flatGridLen in 0..(buf.remaining() / 4))
        require((1 until gridOffsets.size).all { gridOffsets[it] >= gridOffsets[it - 1] })
        val gridNodes = IntArray(flatGridLen) { buf.int.also { require(it in 0 until nodeCount) } }

        val streetNames = ArrayList<String>(nameCount)
        for (i in 0 until nameCount) {
            val slen = buf.short.toInt() and 0xFFFF
            val strBytes = ByteArray(slen)
            buf.get(strBytes)
            streetNames.add(strBytes.decodeToString())
        }

        require(!buf.hasRemaining()) { "Beklenmeyen grafik verisi." }
        return WalkGraph(
            minLat = minLat,
            minLon = minLon,
            maxLat = maxLat,
            maxLon = maxLon,
            nodes = nodes,
            edges = edges,
            csrOffsets = csrOffsets,
            gridRows = gridRows,
            gridCols = gridCols,
            gridOffsets = gridOffsets,
            gridNodes = gridNodes,
            streetNames = streetNames
        )
    }
}


