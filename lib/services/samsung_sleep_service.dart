import 'package:flutter/services.dart';

class SamsungSleepStage {
  final DateTime start;
  final DateTime end;
  final String stage;

  const SamsungSleepStage({
    required this.start,
    required this.end,
    required this.stage,
  });
}

class SamsungSleepService {
  static const _channel = MethodChannel('somnia/samsung');

  Future<bool> requestPermission() async {
    try {
      final ok = await _channel.invokeMethod<bool>('requestSleepPermission');
      return ok ?? false;
    } catch (_) {
      return false;
    }
  }

  Future<List<SamsungSleepStage>> readStages(DateTime start, DateTime end) async {
    final rows = await _channel.invokeListMethod<Map<dynamic, dynamic>>(
      'readSleepStages',
      {
        'start': start.millisecondsSinceEpoch,
        'end': end.millisecondsSinceEpoch,
      },
    );
    return (rows ?? [])
        .map(
          (row) => SamsungSleepStage(
            start: DateTime.fromMillisecondsSinceEpoch(row['start'] as int, isUtc: true),
            end: DateTime.fromMillisecondsSinceEpoch(row['end'] as int, isUtc: true),
            stage: row['stage'] as String,
          ),
        )
        .toList();
  }

  String toCsv(List<SamsungSleepStage> stages) {
    final buffer = StringBuffer('start,end,stage\n');
    for (final s in stages) {
      buffer.writeln(
        '${s.start.millisecondsSinceEpoch},${s.end.millisecondsSinceEpoch},${s.stage}',
      );
    }
    return buffer.toString();
  }
}