// Prints what is on each screenshot, as text, so a run's log says what the app showed without
// anyone downloading the picture: the words Apple's text recogniser finds, top to bottom with
// where they sit, and the colour at nine points (a blank or all-black screen shows up at once).
// Usage: swift turtle/scripts/ios-screen-text.swift PICTURE...   (macOS)
import AppKit
import Foundation
import Vision

for path in CommandLine.arguments.dropFirst() {
    guard let image = NSImage(contentsOfFile: path),
          let cg = image.cgImage(forProposedRect: nil, context: nil, hints: nil)
    else {
        print("== \(path): cannot be read")
        continue
    }
    let request = VNRecognizeTextRequest()
    request.recognitionLevel = .accurate
    request.usesLanguageCorrection = false
    do {
        try VNImageRequestHandler(cgImage: cg, options: [:]).perform([request])
    } catch {
        print("== \(path): text recognition failed: \(error)")
        continue
    }
    var pieces: [(box: CGRect, text: String)] = []
    for observation in request.results ?? [] {
        if let best = observation.topCandidates(1).first {
            pieces.append((observation.boundingBox, best.string))
        }
    }
    // Vision measures from the bottom left; read it as a person does.
    pieces.sort { a, b in
        abs(a.box.midY - b.box.midY) > 0.008 ? a.box.midY > b.box.midY : a.box.minX < b.box.minX
    }
    print("== \(path): \(cg.width)x\(cg.height), \(pieces.count) pieces of text")
    for piece in pieces {
        let down = Int(((1 - piece.box.midY) * 100).rounded())
        let across = Int((piece.box.minX * 100).rounded())
        print("   \(down)% down, \(across)% across: \(piece.text)")
    }
    let bitmap = NSBitmapImageRep(cgImage: cg)
    var colours: [String] = []
    for row in [0.1, 0.5, 0.9] {
        for column in [0.1, 0.5, 0.9] {
            let x = Int(Double(cg.width) * column)
            let y = Int(Double(cg.height) * row)
            if let c = bitmap.colorAt(x: x, y: y)?.usingColorSpace(.sRGB) {
                let r = Int((c.redComponent * 255).rounded())
                let g = Int((c.greenComponent * 255).rounded())
                let b = Int((c.blueComponent * 255).rounded())
                colours.append(String(format: "#%02X%02X%02X", r, g, b))
            } else {
                colours.append("?")
            }
        }
    }
    print("   colours, left to right in three rows from the top: \(colours.joined(separator: " "))")
}
