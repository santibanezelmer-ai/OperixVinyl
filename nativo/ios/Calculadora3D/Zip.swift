// Lector mínimo de ZIP (los .3mf son ZIP). Solo lo necesario: directorio central,
// entradas "stored" (0) y "deflate" (8), descomprimidas con el framework Compression.

import Compression
import Foundation

enum ZipError: Error { case invalid, unsupported }

struct ZipReader {
    struct Entry {
        let name: String
        let method: UInt16
        let compressedSize: Int
        let size: Int
        let localHeaderOffset: Int
    }

    let data: Data
    let entries: [Entry]

    init(_ data: Data) throws {
        self.data = data
        let bytes = [UInt8](data)
        func u16(_ o: Int) -> Int { Int(bytes[o]) | Int(bytes[o + 1]) << 8 }
        func u32(_ o: Int) -> Int { u16(o) | u16(o + 2) << 16 }

        // Fin del directorio central: firma 0x06054b50, buscando desde el final
        guard bytes.count >= 22 else { throw ZipError.invalid }
        var eocd = -1
        var i = bytes.count - 22
        let stop = max(0, bytes.count - 22 - 65535)
        while i >= stop {
            if bytes[i] == 0x50, bytes[i + 1] == 0x4b, bytes[i + 2] == 0x05, bytes[i + 3] == 0x06 { eocd = i; break }
            i -= 1
        }
        guard eocd >= 0 else { throw ZipError.invalid }
        let count = u16(eocd + 10)
        var p = u32(eocd + 16)
        var list: [Entry] = []
        for _ in 0..<count {
            guard p + 46 <= bytes.count, u32(p) == 0x02014b50 else { throw ZipError.invalid }
            let method = UInt16(u16(p + 10))
            let csize = u32(p + 20)
            let size = u32(p + 24)
            let nameLen = u16(p + 28)
            let extraLen = u16(p + 30)
            let commentLen = u16(p + 32)
            let offset = u32(p + 42)
            guard p + 46 + nameLen <= bytes.count else { throw ZipError.invalid }
            let name = String(decoding: bytes[(p + 46)..<(p + 46 + nameLen)], as: UTF8.self)
            list.append(Entry(name: name, method: method, compressedSize: csize, size: size, localHeaderOffset: offset))
            p += 46 + nameLen + extraLen + commentLen
        }
        entries = list
    }

    func read(_ e: Entry) throws -> Data {
        let o = e.localHeaderOffset
        guard o + 30 <= data.count else { throw ZipError.invalid }
        let b = data.startIndex
        let nameLen = Int(data[b + o + 26]) | Int(data[b + o + 27]) << 8
        let extraLen = Int(data[b + o + 28]) | Int(data[b + o + 29]) << 8
        let start = o + 30 + nameLen + extraLen
        guard start + e.compressedSize <= data.count else { throw ZipError.invalid }
        let raw = data.subdata(in: (b + start)..<(b + start + e.compressedSize))
        switch e.method {
        case 0: return raw
        case 8: return try inflate(raw, expected: e.size)
        default: throw ZipError.unsupported
        }
    }

    /// DEFLATE sin cabecera (COMPRESSION_ZLIB de Apple es DEFLATE "crudo").
    private func inflate(_ input: Data, expected: Int) throws -> Data {
        if expected == 0 { return Data() }
        var out = Data(count: expected)
        let written = out.withUnsafeMutableBytes { (dst: UnsafeMutableRawBufferPointer) -> Int in
            input.withUnsafeBytes { (src: UnsafeRawBufferPointer) -> Int in
                compression_decode_buffer(
                    dst.bindMemory(to: UInt8.self).baseAddress!, expected,
                    src.bindMemory(to: UInt8.self).baseAddress!, input.count,
                    nil, COMPRESSION_ZLIB)
            }
        }
        guard written == expected else { throw ZipError.invalid }
        return out
    }
}
