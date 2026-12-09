const VERSION_SPECS = [
    { version: 1, dataCodewords: 19, blocks: [19], eccPerBlock: 7, alignment: [] },
    { version: 2, dataCodewords: 34, blocks: [34], eccPerBlock: 10, alignment: [6, 18] },
    { version: 3, dataCodewords: 55, blocks: [55], eccPerBlock: 15, alignment: [6, 22] },
    { version: 4, dataCodewords: 80, blocks: [80], eccPerBlock: 20, alignment: [6, 26] },
    { version: 5, dataCodewords: 108, blocks: [108], eccPerBlock: 26, alignment: [6, 30] },
    { version: 6, dataCodewords: 136, blocks: [68, 68], eccPerBlock: 18, alignment: [6, 34] },
    { version: 7, dataCodewords: 156, blocks: [78, 78], eccPerBlock: 20, alignment: [6, 22, 38] },
    { version: 8, dataCodewords: 194, blocks: [97, 97], eccPerBlock: 24, alignment: [6, 24, 42] },
    { version: 9, dataCodewords: 232, blocks: [116, 116], eccPerBlock: 30, alignment: [6, 26, 46] },
    { version: 10, dataCodewords: 274, blocks: [68, 68, 69, 69], eccPerBlock: 18, alignment: [6, 28, 50] }
];

const EXP = new Uint8Array(512);
const LOG = new Uint8Array(256);
for (let value = 1, index = 0; index < 255; index += 1) {
    EXP[index] = value;
    LOG[value] = index;
    value <<= 1;
    if (value & 0x100) {
        value ^= 0x11d;
    }
}
for (let index = 255; index < EXP.length; index += 1) {
    EXP[index] = EXP[index - 255];
}

function multiply(left, right) {
    return left === 0 || right === 0 ? 0 : EXP[LOG[left] + LOG[right]];
}

function bitLength(value) {
    let length = 0;
    while (value !== 0) {
        length += 1;
        value >>>= 1;
    }
    return length;
}

function appendBits(bits, value, length) {
    if (length < 0 || length > 31 || bitLength(value) > length) {
        throw new RangeError("QR data does not fit its encoding field");
    }
    for (let index = length - 1; index >= 0; index -= 1) {
        bits.push((value >>> index) & 1);
    }
}

function makeDataCodewords(bytes, spec) {
    const bits = [];
    appendBits(bits, 0b0100, 4);
    appendBits(bits, bytes.length, spec.version < 10 ? 8 : 16);
    for (const byte of bytes) {
        appendBits(bits, byte, 8);
    }

    const capacity = spec.dataCodewords * 8;
    for (let index = 0; index < Math.min(4, capacity - bits.length); index += 1) {
        bits.push(0);
    }
    while (bits.length % 8 !== 0) {
        bits.push(0);
    }

    const codewords = [];
    for (let offset = 0; offset < bits.length; offset += 8) {
        let value = 0;
        for (let bit = 0; bit < 8; bit += 1) {
            value = (value << 1) | bits[offset + bit];
        }
        codewords.push(value);
    }
    for (let pad = 0; codewords.length < spec.dataCodewords; pad += 1) {
        codewords.push(pad % 2 === 0 ? 0xec : 0x11);
    }
    return codewords;
}

function errorCorrection(data, degree) {
    let generator = [1];
    for (let root = 0; root < degree; root += 1) {
        const next = new Array(generator.length + 1).fill(0);
        for (let index = 0; index < generator.length; index += 1) {
            next[index] ^= generator[index];
            next[index + 1] ^= multiply(generator[index], EXP[root]);
        }
        generator = next;
    }

    const remainder = new Array(degree).fill(0);
    for (const byte of data) {
        const factor = byte ^ remainder[0];
        remainder.shift();
        remainder.push(0);
        for (let index = 0; index < degree; index += 1) {
            remainder[index] ^= multiply(generator[index + 1], factor);
        }
    }
    return remainder;
}

function addErrorCorrection(data, spec) {
    const blocks = [];
    let offset = 0;
    for (const length of spec.blocks) {
        const block = data.slice(offset, offset + length);
        blocks.push({ data: block, ecc: errorCorrection(block, spec.eccPerBlock) });
        offset += length;
    }

    const result = [];
    const maxLength = Math.max(...spec.blocks);
    for (let index = 0; index < maxLength; index += 1) {
        for (const block of blocks) {
            if (index < block.data.length) {
                result.push(block.data[index]);
            }
        }
    }
    for (let index = 0; index < spec.eccPerBlock; index += 1) {
        for (const block of blocks) {
            result.push(block.ecc[index]);
        }
    }
    return result;
}

function drawFinder(matrix, centerX, centerY) {
    const size = matrix.length;
    for (let dy = -4; dy <= 4; dy += 1) {
        for (let dx = -4; dx <= 4; dx += 1) {
            const x = centerX + dx;
            const y = centerY + dy;
            if (x >= 0 && x < size && y >= 0 && y < size) {
                const distance = Math.max(Math.abs(dx), Math.abs(dy));
                matrix[y][x] = distance !== 2 && distance !== 4;
            }
        }
    }
}

function drawAlignment(matrix, centerX, centerY) {
    for (let dy = -2; dy <= 2; dy += 1) {
        for (let dx = -2; dx <= 2; dx += 1) {
            matrix[centerY + dy][centerX + dx] = Math.max(Math.abs(dx), Math.abs(dy)) !== 1;
        }
    }
}

function drawVersion(matrix, version) {
    if (version < 7) {
        return;
    }
    let remainder = version;
    for (let index = 0; index < 12; index += 1) {
        remainder = (remainder << 1) ^ ((remainder >>> 11) * 0x1f25);
    }
    const bits = (version << 12) | remainder;
    const size = matrix.length;
    for (let index = 0; index < 18; index += 1) {
        const dark = ((bits >>> index) & 1) !== 0;
        const x = size - 11 + (index % 3);
        const y = Math.floor(index / 3);
        matrix[y][x] = dark;
        matrix[x][y] = dark;
    }
}

function drawFormat(matrix, mask) {
    let remainder = (1 << 3) | mask;
    for (let index = 0; index < 10; index += 1) {
        remainder = (remainder << 1) ^ ((remainder >>> 9) * 0x537);
    }
    const bits = (((1 << 3) | mask) << 10 | remainder) ^ 0x5412;
    const size = matrix.length;
    const firstPositions = [
        [8, 0], [8, 1], [8, 2], [8, 3], [8, 4], [8, 5], [8, 7],
        [8, 8], [7, 8], [5, 8], [4, 8], [3, 8], [2, 8], [1, 8], [0, 8]
    ];
    const secondPositions = [
        [size - 1, 8], [size - 2, 8], [size - 3, 8], [size - 4, 8], [size - 5, 8],
        [size - 6, 8], [size - 7, 8], [size - 8, 8], [8, size - 7], [8, size - 6],
        [8, size - 5], [8, size - 4], [8, size - 3], [8, size - 2], [8, size - 1]
    ];
    for (let index = 0; index < 15; index += 1) {
        const dark = ((bits >>> index) & 1) !== 0;
        const [firstX, firstY] = firstPositions[index];
        const [secondX, secondY] = secondPositions[index];
        matrix[firstY][firstX] = dark;
        matrix[secondY][secondX] = dark;
    }
    matrix[size - 8][8] = true;
}

function maskBit(mask, x, y) {
    switch (mask) {
        case 0: return (x + y) % 2 === 0;
        case 1: return y % 2 === 0;
        case 2: return x % 3 === 0;
        case 3: return (x + y) % 3 === 0;
        case 4: return (Math.floor(y / 2) + Math.floor(x / 3)) % 2 === 0;
        case 5: return (x * y) % 2 + (x * y) % 3 === 0;
        case 6: return ((x * y) % 2 + (x * y) % 3) % 2 === 0;
        case 7: return ((x + y) % 2 + (x * y) % 3) % 2 === 0;
        default: throw new RangeError("Invalid QR mask");
    }
}

function drawCodewords(matrix, codewords, mask) {
    const size = matrix.length;
    let bitIndex = 0;
    let upward = true;
    for (let right = size - 1; right >= 1; right -= 2) {
        if (right === 6) {
            right = 5;
        }
        for (let vertical = 0; vertical < size; vertical += 1) {
            const y = upward ? size - 1 - vertical : vertical;
            for (let offset = 0; offset < 2; offset += 1) {
                const x = right - offset;
                if (matrix[y][x] !== null) {
                    continue;
                }
                const bit = bitIndex < codewords.length * 8
                    ? ((codewords[bitIndex >>> 3] >>> (7 - (bitIndex & 7))) & 1) !== 0
                    : false;
                matrix[y][x] = bit !== maskBit(mask, x, y);
                bitIndex += 1;
            }
        }
        upward = !upward;
    }
}

function penalty(matrix) {
    const size = matrix.length;
    let score = 0;
    const lines = [];
    for (let index = 0; index < size; index += 1) {
        lines.push(matrix[index]);
        lines.push(matrix.map((row) => row[index]));
    }

    for (const line of lines) {
        let color = line[0];
        let run = 1;
        for (let index = 1; index < size; index += 1) {
            if (line[index] === color) {
                run += 1;
                if (run === 5) {
                    score += 3;
                } else if (run > 5) {
                    score += 1;
                }
            } else {
                color = line[index];
                run = 1;
            }
        }

        for (let index = 0; index <= size - 11; index += 1) {
            let pattern = "";
            for (let offset = 0; offset < 11; offset += 1) {
                pattern += line[index + offset] ? "1" : "0";
            }
            if (pattern === "10111010000" || pattern === "00001011101") {
                score += 40;
            }
        }
    }

    for (let y = 0; y < size - 1; y += 1) {
        for (let x = 0; x < size - 1; x += 1) {
            const color = matrix[y][x];
            if (matrix[y][x + 1] === color && matrix[y + 1][x] === color && matrix[y + 1][x + 1] === color) {
                score += 3;
            }
        }
    }

    const darkCount = matrix.reduce((sum, row) => sum + row.filter(Boolean).length, 0);
    score += Math.floor(Math.abs(darkCount * 20 - size * size * 10) / (size * size)) * 10;
    return score;
}

function buildMatrix(spec, codewords, mask) {
    const size = spec.version * 4 + 17;
    const matrix = Array.from({ length: size }, () => new Array(size).fill(null));

    drawFinder(matrix, 3, 3);
    drawFinder(matrix, size - 4, 3);
    drawFinder(matrix, 3, size - 4);

    for (let index = 8; index < size - 8; index += 1) {
        if (matrix[6][index] === null) {
            matrix[6][index] = index % 2 === 0;
        }
        if (matrix[index][6] === null) {
            matrix[index][6] = index % 2 === 0;
        }
    }

    for (const centerY of spec.alignment) {
        for (const centerX of spec.alignment) {
            if (matrix[centerY][centerX] === null) {
                drawAlignment(matrix, centerX, centerY);
            }
        }
    }

    drawVersion(matrix, spec.version);
    drawFormat(matrix, mask);
    drawCodewords(matrix, codewords, mask);
    return matrix;
}

export function createQrMatrix(text) {
    if (typeof text !== "string" || text.length === 0) {
        throw new TypeError("A non-empty URL is required");
    }
    const bytes = new TextEncoder().encode(text);
    const spec = VERSION_SPECS.find((candidate) =>
        bytes.length <= (candidate.dataCodewords * 8 - (candidate.version < 10 ? 12 : 20)) / 8
    );
    if (!spec) {
        throw new RangeError("This URL is too long for the local QR generator (maximum 271 UTF-8 bytes)");
    }

    const data = makeDataCodewords(bytes, spec);
    const codewords = addErrorCorrection(data, spec);
    let bestMatrix = null;
    let bestScore = Infinity;
    for (let mask = 0; mask < 8; mask += 1) {
        const candidate = buildMatrix(spec, codewords, mask);
        const score = penalty(candidate);
        if (score < bestScore) {
            bestScore = score;
            bestMatrix = candidate;
        }
    }
    return bestMatrix;
}

export function downloadQrPng(text, filename, documentRef = globalThis.document, urlApi = globalThis.URL) {
    const matrix = createQrMatrix(text);
    const quietZone = 4;
    const moduleSize = 6;
    const size = (matrix.length + quietZone * 2) * moduleSize;
    const canvas = documentRef.createElement("canvas");
    canvas.width = size;
    canvas.height = size;
    const context = canvas.getContext("2d");
    if (!context) {
        throw new Error("This browser cannot render a QR code");
    }
    context.fillStyle = "#ffffff";
    context.fillRect(0, 0, size, size);
    context.fillStyle = "#111111";
    for (let y = 0; y < matrix.length; y += 1) {
        for (let x = 0; x < matrix.length; x += 1) {
            if (matrix[y][x]) {
                context.fillRect((x + quietZone) * moduleSize, (y + quietZone) * moduleSize, moduleSize, moduleSize);
            }
        }
    }

    return new Promise((resolve, reject) => {
        canvas.toBlob((blob) => {
            if (!blob) {
                reject(new Error("The QR image could not be created"));
                return;
            }
            const objectUrl = urlApi.createObjectURL(blob);
            const anchor = documentRef.createElement("a");
            anchor.href = objectUrl;
            anchor.download = filename;
            anchor.hidden = true;
            documentRef.body.append(anchor);
            anchor.click();
            anchor.remove();
            globalThis.setTimeout(() => urlApi.revokeObjectURL(objectUrl), 1000);
            resolve();
        }, "image/png");
    });
}
