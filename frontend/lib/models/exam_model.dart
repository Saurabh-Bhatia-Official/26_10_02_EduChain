class ExamModel {
  final String id;
  final String title;
  final String courseCode;
  final String courseName;
  final String date;
  final String time;
  final String room;
  final int durationMinutes;
  final int totalMarks;
  final String status; // 'Upcoming', 'Live', 'Completed'
  final String? syllabus;
  final int? score;

  ExamModel({
    required this.id,
    required this.title,
    required this.courseCode,
    required this.courseName,
    required this.date,
    required this.time,
    required this.room,
    required this.durationMinutes,
    required this.totalMarks,
    this.status = '',
    this.syllabus,
    this.score,
  });

  factory ExamModel.fromJson(Map<String, dynamic> json) {
    return ExamModel(
      id: json['id']?.toString() ?? '',
      title: json['title']?.toString() ?? '',
      courseCode: json['courseCode']?.toString() ?? '',
      courseName: json['courseName']?.toString() ?? '',
      date: json['examDate']?.toString() ?? json['date']?.toString() ?? '',
      time: json['time']?.toString() ?? '',
      room: json['room']?.toString() ?? '',
      durationMinutes: (json['durationMinutes'] as num?)?.toInt() ?? 0,
      totalMarks: (json['totalMarks'] as num?)?.toInt() ?? 0,
      status: json['status']?.toString() ?? '',
      syllabus: json['syllabus']?.toString(),
      score: (json['score'] as num?)?.toInt(),
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'id': id,
      'title': title,
      'courseCode': courseCode,
      'courseName': courseName,
      'date': date,
      'time': time,
      'room': room,
      'durationMinutes': durationMinutes,
      'totalMarks': totalMarks,
      'status': status,
      'syllabus': syllabus,
      if (score != null) 'score': score,
    };
  }
}

